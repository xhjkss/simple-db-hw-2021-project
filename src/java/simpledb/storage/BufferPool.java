package simpledb.storage;

import simpledb.common.Database;
import simpledb.common.Permissions;
import simpledb.common.DbException;
import simpledb.transaction.TransactionAbortedException;
import simpledb.transaction.TransactionId;
import simpledb.transaction.lock.LockManager;


import java.io.*;

import java.util.*;

/**
 * BufferPool 管理从磁盘向内存中读取和写入页面的操作。
 * AccessMethod 访问方法会调用它以检索页面，并从适当的位置获取页面。
 * BufferPool 还负责锁定相关页面。比如，当事务获取页面时，BufferPool 会检查该事务是否具有读取 或 写入页面的适当锁。
 *
 * @Threadsafe 所有字段均为最终字段
 */
public class BufferPool {

    /**
     * 每页的字节数，包括标头
     */
    private static final int DEFAULT_PAGE_SIZE = 4096;

    /**
     * 传递给构造函数的默认页数。这会被其他类使用。
     * BufferPool 应改用构造函数的 numPages 参数。
     */
    public static final int DEFAULT_PAGES = 50;

    /**
     * 一个页面的字节数
     * TODO: 个人认为BufferPool应该设置为单例对象，因为多添加了pageSize变量，说明pageSize应该因不同BufferPool实例而异，但是pageSize却设置为了静态变量
     */
    private static int pageSize = DEFAULT_PAGE_SIZE;

    /**
     * 事务获取不到锁时需要等待，由于实际用的是sleep来体现等待，此处参数是sleep的时间
     */
    private static final long SLEEP_INTERVAL = 500L;

    /**
     * 当事务进行了DEADLOCK_DETECTION_FREQUENCY获取锁，且获取不到锁时，就进行死锁检测
     */
    private static final int DEADLOCK_DETECTION_FREQUENCY = 5;

    /**
     * 缓冲池中允许的最大页面数
     */
    public final int numPages;

    /**
     * 缓冲池中存储页面的哈希表
     */
    private HashMap<PageId, Page> pid2page;

    /**
     * 页面替换策略
     */
    private PageReplacementStrategy pageReplacementStrategy;

    /**
     * 锁管理器
     */
    private final LockManager lockManager;

    /**
     * 创建一个 BufferPool，最多可缓存 numPages 页。
     *
     * @param numPages 此缓冲池中的最大页数。
     */
    public BufferPool(int numPages) {
        this.numPages = numPages;
        this.pid2page = new HashMap<>(numPages);
        this.pageReplacementStrategy = new LRUKStrategy();
        this.lockManager = new LockManager();
    }

    public static int getPageSize() {
        return pageSize;
    }

    // THIS FUNCTION SHOULD ONLY BE USED FOR TESTING!!
    public static void setPageSize(int pageSize) {
        BufferPool.pageSize = pageSize;
    }

    // THIS FUNCTION SHOULD ONLY BE USED FOR TESTING!!
    public static void resetPageSize() {
        BufferPool.pageSize = DEFAULT_PAGE_SIZE;
    }

    /**
     * 检索具有关联权限的指定页面。将获取一个锁，如果该锁被另一个事务持有，则可能会阻塞。
     * 获取页面时需要通过缓冲池，优先从缓冲池中查找检索所需页面，否则从磁盘进行加载。
     * 如果缓冲池存在对应页面，则应返回该页面。如果不存在，则应将其添加到缓冲池中并返回。
     * 如果缓冲池中的空间不足，则应逐出一个页面，并在其位置添加新页面。
     *
     * @param tid  请求页面的事务ID
     * @param pid  页面的ID
     * @param perm 页面上请求的权限
     * @return 页面
     * @throws TransactionAbortedException
     * @throws DbException
     */
    public Page getPage(TransactionId tid, PageId pid, Permissions perm) throws TransactionAbortedException, DbException {
        boolean locked = false;
        Integer count = 0;
        do {
            locked = lockManager.tryAcquirePageLock(tid, pid, perm);
            count++;
            if (!locked) {
                if (count >= DEADLOCK_DETECTION_FREQUENCY) {
                    boolean deadlock = lockManager.detectDeadlock(tid);
                    // 如果检测到死锁，则杀死该线程
                    if (deadlock) {
                        lockManager.clearAllPageLock(tid);
                        throw new TransactionAbortedException();
                    }
                }
                // todo:这里是线程主动休眠，但是会空转cpu，等研究明白就使用juc来实现线程真正阻塞和唤醒
                try {
                    Thread.sleep(SLEEP_INTERVAL);
                } catch (InterruptedException e) {
                    throw new RuntimeException(e);
                }
            }
        } while (!locked);

        // 直接命中
        if (pid2page.containsKey(pid)) {
            // 使用页面替换策略标记页面
            pageReplacementStrategy.markPage(pid);
            return pid2page.get(pid);
        } else {
            // 未命中，访问磁盘加载页面并缓存
            DbFile dbFile = Database.getCatalog().getDatabaseFile(pid.getTableId());
            Page newPage = dbFile.readPage(pid);
            pageReplacementStrategy.addNewPage(pid, newPage);
            return newPage;
        }
    }

    /**
     * 检查页面是否在缓冲池中
     *
     * @param pid
     * @return
     */
    public boolean checkPage(PageId pid) {
        return pid2page.containsKey(pid);
    }

    /**
     * 解除页面上的锁。
     * 调用此函数非常危险，并且可能会导致错误的行为。
     *
     * @param tid 请求解锁的事务ID
     * @param pid 要解锁的页面ID
     */
    public void unsafeReleasePage(TransactionId tid, PageId pid) {
        lockManager.releasePageLock(tid, pid);
    }

    /**
     * 释放与给定事务关联的所有锁。
     *
     * @param tid 请求解锁事务ID
     */
    public void transactionComplete(TransactionId tid) {
        // some code goes here
        // not necessary for lab1|lab2
    }

    /**
     * 如果指定的事务在指定页面上有锁，则返回 true
     *
     * @param tid 事务id
     * @param pid 页面id
     * @return
     */
    public boolean holdsLock(TransactionId tid, PageId pid) {
        return lockManager.holdPageLock(tid, pid);
    }


    /**
     * 提交或中止给定事务，释放与事务关联的所有锁。
     *
     * @param tid    请求解锁的事务ID
     * @param commit 一个标志，指示我们应该提交还是中止
     */
    public void transactionComplete(TransactionId tid, boolean commit) {
        // some code goes here
        // not necessary for lab1|lab2
    }

    /**
     * 代表事务 tid 向指定的表添加元组。
     * 将在元组添加到的页面和任何其他更新的页面上获取写入锁（lab2 不需要锁获取）。如果无法获取锁，则可能会阻塞。
     * 通过调用其 markDirty 位，将作弄脏的任何页面标记为脏页面，并将已弄脏的任何页面的版本添加到缓存中（替换这些页面的任何现有版本），以便将来的请求看到最新的页面。
     *
     * @param tid     添加元组的事务ID
     * @param tableId 要将元组添加到的表ID
     * @param t       要添加的元组
     * @throws DbException
     * @throws IOException
     * @throws TransactionAbortedException
     */
    public void insertTuple(TransactionId tid, int tableId, Tuple t) throws DbException, IOException, TransactionAbortedException {
        // todo: 目前没有实现事务和权限，之后完成事务管理部分再来完善
        // 先获取对应表的数据库文件
        DbFile databaseFile = Database.getCatalog().getDatabaseFile(tableId);
        // 调用数据库文件的插入元组方法
        databaseFile.insertTuple(tid, t);
    }

    /**
     * 从缓冲池中删除指定的 Tuple。
     * 将在 Tuple 从中删除的页面和更新的任何其他页面上获取写锁。如果无法获取锁，则可能会阻塞。
     * 通过调用其 markDirty 位，将作弄脏的任何页面标记为脏页面，并将已弄脏的任何页面的版本添加到缓存中（替换这些页面的任何现有版本），以便将来的请求看到最新的页面。
     *
     * @param tid 删除 Tuple 的事务ID
     * @param t   要删除的元组
     * @throws DbException
     * @throws IOException
     * @throws TransactionAbortedException
     */
    public void deleteTuple(TransactionId tid, Tuple t) throws DbException, IOException, TransactionAbortedException {
        // todo: 目前没有实现事务和权限，之后完成事务管理部分再来完善
        // 先获取对应表的数据库文件
        DbFile databaseFile = Database.getCatalog().getDatabaseFile(t.getRecordId().getPageId().getTableId());
        // 调用数据库文件的删除元组方法
        databaseFile.deleteTuple(tid, t);
    }

    /**
     * 将所有脏页刷新到磁盘。
     * 注意：使用这个例程时要小心，它会将脏数据写入磁盘，因此如果在 NO STEAL 模式下运行，则会破坏 simpledb。
     *
     * @throws IOException
     */
    public synchronized void flushAllPages() throws IOException {
        // 遍历所有页面
        for (PageId pid : pid2page.keySet()) {
            // 刷新页面
            flushPage(pid);
        }
    }

    /**
     * 从缓冲池中删除特定的页面。
     * 恢复管理器需要确保缓冲池不会在其缓存中保留回滚页面。
     * 也被 B+ 树文件用于确保从缓存中删除已删除的页面，以便可以安全地重复使用它们
     *
     * @param pid 待删除页面的ID
     */
    public synchronized void discardPage(PageId pid) {
        // some code goes here
        // not necessary for lab1
    }

    /**
     * 将特定页面刷新到磁盘，TODO:不会从缓存池中删除该页面，从缓存池删除页面的方法只能调用evictPage()
     *
     * @param pid 指示要刷新页面的ID
     * @throws IOException
     */
    private synchronized void flushPage(PageId pid) throws IOException {
        Page page = pid2page.get(pid);
        if (page.isDirty() != null) {
            DbFile dbFile = Database.getCatalog().getDatabaseFile(pid.getTableId());
            dbFile.writePage(page);
            page.markDirty(false, null);
        }
    }

    /**
     * 将指定事务的所有页面写入磁盘。
     *
     * @param tid 事务ID
     * @throws IOException
     */
    public synchronized void flushPages(TransactionId tid) throws IOException {
        for (PageId pid : pid2page.keySet()) {
            if (pid2page.get(pid).isDirty() == tid) {
                flushPage(pid);
            }
        }
    }

    /**
     * 放弃缓冲池中的页面，将页面刷新到磁盘，以确保在磁盘上更新脏页。
     *
     * @throws DbException
     */
    private synchronized void evictPage() throws DbException {
        pageReplacementStrategy.evictPage();
    }

    /**
     * 页面替换策略，采用模板方法模式，只需调用addNewPage()，evictPage()方法即可
     */
    private abstract class PageReplacementStrategy {
        /**
         * 选择要替换的页面
         *
         * @return 被替换的页面
         */
        public abstract PageId selectPage();

        /**
         * 添加页面到缓冲池，控制页面的数量
         *
         * @param pageId
         * @param page
         */
        private void addNewPage(PageId pageId, Page page) {
            // 先逐出页面，后添加页面
            // 因为不同策略有限定长度的缓存容器(缓存其他信息)，需要先逐出页面，为缓存容器腾出空间，再添加页面
            if (pid2page.size() >= numPages) {
                // 选择要替换的页面
                PageId oldPage = selectPage();
                // 替换页面
                try {
                    flushPage(oldPage);
                    pid2page.remove(oldPage);
                } catch (IOException e) {
                    throw new RuntimeException(e);
                }
            }
            doAddNewPage(pageId, page);
        }

        /**
         * 添加页面到缓冲池的实际发生动作，此为抽象方法，
         *
         * @param pageId
         * @param page
         */
        public abstract void doAddNewPage(PageId pageId, Page page);

        /**
         * 逐出页面，TODO:根据lab4文档2.6小节Implementing NO STEAL需求，我们不能驱逐被一个未提交事务持有锁的脏页
         */
        private void evictPage() throws DbException {
            boolean evicted = false;
            while (!evicted && pid2page.size() > 0) {
                // 选择要逐出的页面
                PageId oldPage = selectPage();
                if(!lockManager.pageLocked(oldPage)){
                    // 锁住该页面，防止其他线程访问该页面，对该页面进行驱逐
                    synchronized (oldPage) {
                        if(!lockManager.pageLocked(oldPage) && pid2page.get(oldPage).isDirty() == null){
                            // 逐出页面
                            try {
                                flushPage(oldPage);
                                pid2page.remove(oldPage);
                            } catch (IOException e) {
                                throw new RuntimeException(e);
                            }
                            evicted = true;
                        }
                    }
                }
            }
            if(!evicted){
                throw new DbException("All pages are dirty, cannot evict any page");
            }
        }

        /**
         * 标记页面，此为扩展接口
         *
         * @param pageId
         */
        protected void markPage(PageId pageId) {
        }
    }

    /**
     * 先进先出置换算法，First In First Out
     */
    private class FIFOStrategy extends PageReplacementStrategy {
        /**
         * FIFO队列
         */
        Queue<PageId> pageQueue;

        private FIFOStrategy() {
            pageQueue = new ArrayDeque<>(numPages);
        }

        @Override
        public PageId selectPage() {
            if (pageQueue.isEmpty()) {
                return null;
            }
            // 选择队列中的第一个页面，并将其从队列中删除
            return pageQueue.poll();
        }

        @Override
        public void doAddNewPage(PageId pageId, Page page) {
            // 添加页面到缓冲池
            pid2page.put(pageId, page);
            // 将页面添加到队列中
            pageQueue.offer(pageId);
        }
    }

    /**
     * 最近最少使用置换算法，Least Recently Used
     */
    private class LRUStrategy extends PageReplacementStrategy {
        /**
         * 辅助对象
         */
        private LRUCache<PageId, Page> lruCache;

        private LRUStrategy() {
            lruCache = new LRUCache<>(numPages);
        }

        @Override
        public PageId selectPage() {
            if (lruCache.size == 0) {
                return null;
            }
            // 选择双向链表中的最后一个页面，并将其从策略缓存中删除
            return lruCache.removeLastAndGetKey();
        }

        @Override
        public void doAddNewPage(PageId pageId, Page page) {
            // 添加页面到缓冲池
            pid2page.put(pageId, page);
            // 将页面添加到缓存中
            lruCache.put(pageId, page);
        }

        @Override
        protected void markPage(PageId pageId) {
            // TODO:因为LRUCache的get方法会自动将对应结点移动到头部，所以这里不需要再调用moveToHead方法，不需要其他操作
            Page page = lruCache.get(pageId);
        }

        // 该类参考力扣题目146.LRU缓存:https://leetcode.cn/problems/lru-cache?envType=problem-list-v2&envId=xvylblx6
        private class LRUCache<K, V> {
            /**
             * 双链表结点
             */
            private class DLinkedNode {
                // 结点的key和value
                K key;
                V value;
                // 前后指针
                DLinkedNode prev;
                DLinkedNode next;

                public DLinkedNode() {
                }

                public DLinkedNode(K _key, V _value) {
                    key = _key;
                    value = _value;
                }
            }

            // 哈希表，方便定位对应结点进行操作
            private Map<K, DLinkedNode> cache = new HashMap<K, DLinkedNode>();
            // 双向链表中存储结点的个数
            private int size;
            // 缓存的最大容量
            private int capacity;
            // 双向链表的头部和尾部，伪头部和伪尾部，方便边界操作
            private DLinkedNode head, tail;

            public LRUCache(int capacity) {
                this.size = 0;
                this.capacity = capacity;
                // 使用伪头部和伪尾部节点
                head = new DLinkedNode();
                tail = new DLinkedNode();
                head.next = tail;
                tail.prev = head;
            }

            // TODO:get方法会自动将对应结点移动到头部
            public V get(K key) {
                DLinkedNode node = cache.get(key);
                if (node == null) {
                    return null;
                }
                // 如果 key 存在，先通过哈希表定位，再移到头部
                moveToHead(node);
                return node.value;
            }

            // TODO:put方法会自动将对应结点移动到头部
            public void put(K key, V value) {
                DLinkedNode node = cache.get(key);
                if (node == null) {
                    // 如果 key 不存在，创建一个新的节点
                    DLinkedNode newNode = new DLinkedNode(key, value);
                    // 添加进哈希表
                    cache.put(key, newNode);
                    // 添加至双向链表的头部
                    addToHead(newNode);
                    ++size;
                    if (size > capacity) {
                        // 如果超出容量，删除双向链表的尾部节点
                        DLinkedNode tail = removeTail();
                        // 删除哈希表中对应的项
                        cache.remove(tail.key);
                        --size;
                    }
                } else {
                    // 如果 key 存在，先通过哈希表定位，再修改 value，并移到头部
                    node.value = value;
                    moveToHead(node);
                }
            }

            // 删除最后一个结点方法
            public K removeLastAndGetKey() {
                if (size == 0) {
                    return null;
                }
                // 删除双向链表的尾部节点
                DLinkedNode node = tail.prev;
                if (node != null && node != head) {
                    // 如果 key 存在，从双链表和哈希表中删除对应的结点
                    // 删除双向链表中的结点
                    removeNode(node);
                    // 删除哈希表中的结点
                    cache.remove(node.key);
                    // 更新缓存的大小
                    size--;
                    return node.key;
                }
                return null;
            }

            // 删除最后一个结点方法
            public V removeLastAndGetValue() {
                if (size == 0) {
                    return null;
                }
                // 删除双向链表的尾部节点
                DLinkedNode node = tail.prev;
                if (node != null && node != head) {
                    // 如果 key 存在，从双链表和哈希表中删除对应的结点
                    // 删除双向链表中的结点
                    removeNode(node);
                    // 删除哈希表中的结点
                    cache.remove(node.key);
                    // 更新缓存的大小
                    size--;
                    return node.value;
                }
                return null;
            }

            // 删除方法
            public V remove(K key) {
                DLinkedNode node = cache.get(key);
                if (node != null) {
                    // 如果 key 存在，从双链表和哈希表中删除对应的结点
                    // 删除双向链表中的结点
                    removeNode(node);
                    // 删除哈希表中的结点
                    cache.remove(key);
                    // 更新缓存的大小
                    size--;
                    return node.value;
                }
                return null;
            }

            private void addToHead(DLinkedNode node) {
                node.prev = head;
                node.next = head.next;
                head.next.prev = node;
                head.next = node;
            }

            private void removeNode(DLinkedNode node) {
                node.prev.next = node.next;
                node.next.prev = node.prev;
            }

            private void moveToHead(DLinkedNode node) {
                removeNode(node);
                addToHead(node);
            }

            private DLinkedNode removeTail() {
                DLinkedNode res = tail.prev;
                removeNode(res);
                return res;
            }
        }
    }

    /**
     * LRU-K算法是一种缓存替换策略，它是LRU（最近最少使用）算法的扩展。
     * LRU-K算法通过记录每个页面的最近K次访问时间，来决定哪个页面应该被替换。
     * 其核心思想是：如果一个页面在最近K次访问中距离当前时间最远，那么它更有可能在未来不被访问，从而被优先替换。
     */
    private class LRUKStrategy extends PageReplacementStrategy {
        /**
         * LRU-K算法的历史记录，记录页面信息，即页面的访问历史，这是一个辅助类
         */
        private class HistoryRecord {
            /**
             * 页面
             */
            private Page page;
            /**
             * 页面访问次数
             */
            private Integer count;

            private HistoryRecord(Page page) {
                this.page = page;
                this.count = 0;
            }
        }

        /**
         * LRU-K算法的默认K值
         */
        private final Integer DEFAULT_K = 7;
        /**
         * LRU-K算法的K值
         */
        private Integer k = DEFAULT_K;
        /**
         * LRU-K算法的缓存，当前页面访问次数超过K次时放入kCache
         */
        private LRUCache<PageId, Page> kCache;
        /**
         * LRU-K算法的缓存，当前页面访问次数为超过K次时放入KCache
         */
        private LRUCache<PageId, HistoryRecord> historyCache;

        private LRUKStrategy() {
            kCache = new LRUCache<>(numPages);
            historyCache = new LRUCache<>(numPages);
        }

        @Override
        public PageId selectPage() {
            // 如果kCache和historyCache都为空，则返回null
            if (kCache.size + historyCache.size == 0) {
                return null;
            }
            // 优先从historyCache中选择页面
            if (historyCache.size > 0) {
                // 选择historyCache中的最后一个页面，并将其从策略缓存中删除
                return historyCache.removeLastAndGetKey();
            }
            // 如果historyCache为空，则从kCache中选择页面
            if (kCache.size > 0) {
                return kCache.removeLastAndGetKey();
            }
            return null;
        }

        @Override
        public void doAddNewPage(PageId pageId, Page page) {
            // 添加页面到缓冲池
            pid2page.put(pageId, page);
            // 首先将页面添加到历史记录缓存中
            historyCache.put(pageId, new HistoryRecord(page));
        }

        @Override
        protected void markPage(PageId pageId) {
            // TODO:因为LRUCache的get方法会自动将对应结点移动到头部，所以这里不需要再调用moveToHead方法，不需要其他操作
            // 首先从kCache缓存中获取页面，如果不存在，则从historyCache缓存中获取页面
            Page page = kCache.get(pageId);
            if (page == null) {
                // 如果kCache中不存在，则从historyCache中获取页面
                HistoryRecord historyRecord = historyCache.get(pageId);
                if (historyRecord != null) {
                    // 更新页面访问次数
                    historyRecord.count++;
                    // 如果页面访问次数超过K值，则将其从历史记录缓存中删除，并添加到kCache中
                    if (historyRecord.count >= k) {
                        // 删除历史记录缓存中的页面
                        historyCache.remove(pageId);
                        // 将页面添加到kCache中
                        kCache.put(pageId, historyRecord.page);
                    }
                }
            } else {
                // TODO:如果kCache中存在，则不需要做任何操作，因为LRUCache的get方法会自动将对应结点移动到头部
            }
        }

        // 该类参考力扣题目146.LRU缓存:https://leetcode.cn/problems/lru-cache?envType=problem-list-v2&envId=xvylblx6
        private class LRUCache<K, V> {
            /**
             * 双链表结点
             */
            private class DLinkedNode {
                // 结点的key和value
                K key;
                V value;
                // 前后指针
                DLinkedNode prev;
                DLinkedNode next;

                public DLinkedNode() {
                }

                public DLinkedNode(K _key, V _value) {
                    key = _key;
                    value = _value;
                }
            }

            // 哈希表，方便定位对应结点进行操作
            private Map<K, DLinkedNode> cache = new HashMap<K, DLinkedNode>();
            // 双向链表中存储结点的个数
            private int size;
            // 缓存的最大容量
            private int capacity;
            // 双向链表的头部和尾部，伪头部和伪尾部，方便边界操作
            private DLinkedNode head, tail;

            public LRUCache(int capacity) {
                this.size = 0;
                this.capacity = capacity;
                // 使用伪头部和伪尾部节点
                head = new DLinkedNode();
                tail = new LRUCache.DLinkedNode();
                head.next = tail;
                tail.prev = head;
            }

            // TODO:get方法会自动将对应结点移动到头部
            public V get(K key) {
                DLinkedNode node = cache.get(key);
                if (node == null) {
                    return null;
                }
                // 如果 key 存在，先通过哈希表定位，再移到头部
                moveToHead(node);
                return node.value;
            }

            // TODO:put方法会自动将对应结点移动到头部
            public void put(K key, V value) {
                DLinkedNode node = cache.get(key);
                if (node == null) {
                    // 如果 key 不存在，创建一个新的节点
                    DLinkedNode newNode = new DLinkedNode(key, value);
                    // 添加进哈希表
                    cache.put(key, newNode);
                    // 添加至双向链表的头部
                    addToHead(newNode);
                    ++size;
                    if (size > capacity) {
                        // 如果超出容量，删除双向链表的尾部节点
                        DLinkedNode tail = removeTail();
                        // 删除哈希表中对应的项
                        cache.remove(tail.key);
                        --size;
                    }
                } else {
                    // 如果 key 存在，先通过哈希表定位，再修改 value，并移到头部
                    node.value = value;
                    moveToHead(node);
                }
            }

            // 删除最后一个结点方法
            public K removeLastAndGetKey() {
                if (size == 0) {
                    return null;
                }
                // 删除双向链表的尾部节点
                DLinkedNode node = tail.prev;
                if (node != null && node != head) {
                    // 如果 key 存在，从双链表和哈希表中删除对应的结点
                    // 删除双向链表中的结点
                    removeNode(node);
                    // 删除哈希表中的结点
                    cache.remove(node.key);
                    // 更新缓存的大小
                    size--;
                    return node.key;
                }
                return null;
            }

            // 删除最后一个结点方法
            public V removeLastAndGetValue() {
                if (size == 0) {
                    return null;
                }
                // 删除双向链表的尾部节点
                DLinkedNode node = tail.prev;
                if (node != null && node != head) {
                    // 如果 key 存在，从双链表和哈希表中删除对应的结点
                    // 删除双向链表中的结点
                    removeNode(node);
                    // 删除哈希表中的结点
                    cache.remove(node.key);
                    // 更新缓存的大小
                    size--;
                    return node.value;
                }
                return null;
            }

            // 删除方法
            public V remove(K key) {
                DLinkedNode node = cache.get(key);
                if (node != null) {
                    // 如果 key 存在，从双链表和哈希表中删除对应的结点
                    // 删除双向链表中的结点
                    removeNode(node);
                    // 删除哈希表中的结点
                    cache.remove(key);
                    // 更新缓存的大小
                    size--;
                    return node.value;
                }
                return null;
            }

            private void addToHead(DLinkedNode node) {
                node.prev = head;
                node.next = head.next;
                head.next.prev = node;
                head.next = node;
            }

            private void removeNode(DLinkedNode node) {
                node.prev.next = node.next;
                node.next.prev = node.prev;
            }

            private void moveToHead(DLinkedNode node) {
                removeNode(node);
                addToHead(node);
            }

            private DLinkedNode removeTail() {
                DLinkedNode res = tail.prev;
                removeNode(res);
                return res;
            }
        }
    }

    /**
     * 是最不经常使用置换算法，Least Recently Used
     */
    private class LFUStrategy extends PageReplacementStrategy {
        /**
         * 辅助对象
         */
        private LFUCache<PageId, Page> cache;

        private LFUStrategy() {
            cache = new LFUCache<>(numPages);
        }

        @Override
        public PageId selectPage() {
            if (cache.keyTable.size() == 0) {
                return null;
            }
            // 选择访问频次最少的页面，并将其从策略缓存中删除
            LFUCache<PageId, Page>.Node tailNode = cache.freqTable.get(cache.minfreq).getTail();
            cache.keyTable.remove(tailNode.key);
            cache.freqTable.get(cache.minfreq).remove(tailNode);
            return tailNode.key;
        }

        @Override
        public void doAddNewPage(PageId pageId, Page page) {
            // 添加页面到缓冲池
            pid2page.put(pageId, page);
            // 将页面添加到缓存中
            cache.put(pageId, page);
        }

        @Override
        protected void markPage(PageId pageId) {
            // TODO:因为LRUCache的get方法会自动将对应结点移动到头部，所以这里不需要再调用moveToHead方法，不需要其他操作
            Page page = cache.get(pageId);
        }

        // 该类参考力扣题目460.LFU缓存:https://leetcode.cn/problems/lfu-cache
        private class LFUCache<K, V> {
            /**
             * 缓存中的最小频率
             */
            Integer minfreq;
            /**
             * 缓存的最大容量
             */
            Integer capacity;
            /**
             * 缓存<键,对应结点>，方便通过指定键快速定位到对应结点，结点是存储再双链表中的
             */
            Map<K, Node> keyTable;
            /**
             * 每个频次都有一个双链表，当结点的频次增加时，结点会被移动到对应频次的双链表中
             */
            Map<Integer, DoublyLinkedList> freqTable;

            public LFUCache(Integer capacity) {
                this.minfreq = 0;
                this.capacity = capacity;
                keyTable = new HashMap<K, Node>();
                freqTable = new HashMap<Integer, DoublyLinkedList>();
            }

            // TODO:因为LRUCache的get方法会自动将对应结点的访问频次增加
            public V get(K key) {
                if (capacity == 0) {
                    return null;
                }
                if (!keyTable.containsKey(key)) {
                    return null;
                }
                Node node = keyTable.get(key);
                V val = node.val;
                Integer freq = node.freq;
                freqTable.get(freq).remove(node);
                // 如果当前链表为空，我们需要在哈希表中删除，且更新minFreq
                if (freqTable.get(freq).size == 0) {
                    freqTable.remove(freq);
                    if (minfreq == freq) {
                        minfreq += 1;
                    }
                }
                // 插入到 freq + 1 中
                DoublyLinkedList list = freqTable.getOrDefault(freq + 1, new DoublyLinkedList());
                list.addFirst(new Node(key, val, freq + 1));
                freqTable.put(freq + 1, list);
                keyTable.put(key, freqTable.get(freq + 1).getHead());
                return val;
            }

            public void put(K key, V value) {
                if (capacity == 0) {
                    return;
                }
                if (!keyTable.containsKey(key)) {
                    // 缓存已满，需要进行删除操作
                    if (keyTable.size() == capacity) {
                        // 通过 minFreq 拿到 freqTable[minFreq] 链表的末尾节点
                        Node node = freqTable.get(minfreq).getTail();
                        keyTable.remove(node.key);
                        freqTable.get(minfreq).remove(node);
                        if (freqTable.get(minfreq).size == 0) {
                            freqTable.remove(minfreq);
                        }
                    }
                    DoublyLinkedList list = freqTable.getOrDefault(1, new DoublyLinkedList());
                    list.addFirst(new Node(key, value, 1));
                    freqTable.put(1, list);
                    keyTable.put(key, freqTable.get(1).getHead());
                    minfreq = 1;
                } else {
                    // 与 get 操作基本一致，除了需要更新缓存的值
                    Node node = keyTable.get(key);
                    int freq = node.freq;
                    freqTable.get(freq).remove(node);
                    if (freqTable.get(freq).size == 0) {
                        freqTable.remove(freq);
                        if (minfreq == freq) {
                            minfreq += 1;
                        }
                    }
                    DoublyLinkedList list = freqTable.getOrDefault(freq + 1, new DoublyLinkedList());
                    list.addFirst(new Node(key, value, freq + 1));
                    freqTable.put(freq + 1, list);
                    keyTable.put(key, freqTable.get(freq + 1).getHead());
                }
            }

            private class Node {
                K key;
                V val;
                Integer freq;
                Node prev, next;

                Node() {
                    this(null, null, -1);
                }

                Node(K key, V val, Integer freq) {
                    this.key = key;
                    this.val = val;
                    this.freq = freq;
                }
            }

            private class DoublyLinkedList {
                Node dummyHead, dummyTail;
                int size;

                DoublyLinkedList() {
                    dummyHead = new Node();
                    dummyTail = new Node();
                    dummyHead.next = dummyTail;
                    dummyTail.prev = dummyHead;
                    size = 0;
                }

                public void addFirst(Node node) {
                    Node prevHead = dummyHead.next;
                    node.prev = dummyHead;
                    dummyHead.next = node;
                    node.next = prevHead;
                    prevHead.prev = node;
                    size++;
                }

                public void remove(Node node) {
                    Node prev = node.prev, next = node.next;
                    prev.next = next;
                    next.prev = prev;
                    size--;
                }

                public Node getHead() {
                    return dummyHead.next;
                }

                public Node getTail() {
                    return dummyTail.prev;
                }
            }
        }


    }
}
