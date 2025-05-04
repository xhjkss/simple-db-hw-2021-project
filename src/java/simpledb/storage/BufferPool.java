package simpledb.storage;

import simpledb.common.Database;
import simpledb.common.Permissions;
import simpledb.common.DbException;
import simpledb.index.BTreePageId;
import simpledb.transaction.TransactionAbortedException;
import simpledb.transaction.TransactionId;
import simpledb.transaction.lock.LockManager;

import java.io.*;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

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
     * <p>
     * TODO:
     *  因为有些测试将页面标记为脏，但没有使用事务模块进行提交事务，导致脏页面不能刷新到磁盘，使缓存池页面爆满，全是脏页，不能进行页面置换，所以这里将缓存池默认页数提高
     *  涉及到的测试方法是{@link simpledb.BTreeFileInsertTest#testSplitInternalPages()}
     * <p>
     * todo:等研究完日志模块再将缓存池默认页数调会原样，然后在日志模块中写入相关页面信息，将未提交事务涉及的脏页刷新到磁盘中
     */
    public static final int DEFAULT_PAGES = 1000;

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
        this.pageReplacementStrategy = new FIFOStrategy(numPages);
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
        Page page = pageReplacementStrategy.getPage(pid);
        if (page != null) {
            // 使用页面替换策略标记页面
            pageReplacementStrategy.markPage(pid);
            return page;
        } else {
            // 未命中，访问磁盘加载页面并缓存
            return pageReplacementStrategy.loadPageFromDbFile(pid);
        }
    }

    /**
     * 检查页面是否在缓冲池中
     *
     * @param pid
     * @return
     */
    public boolean checkPage(PageId pid) {
        return pageReplacementStrategy.getPage(pid) != null;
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
        transactionComplete(tid, true);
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
     * @param commit TODO:一个标志，指示我们应该提交还是中止，true为提交，false为中止
     */
    public void transactionComplete(TransactionId tid, boolean commit) {
        if (commit) {
            flushPages(tid);
        } else {
            transactionRollback(tid);
        }
        lockManager.clearAllPageLock(tid);
    }

    /**
     * 事务回滚，撤销该事务对page造成的改变
     *
     * @param tid 事务id
     * @throws IOException
     */
    public void transactionRollback(TransactionId tid) {
        synchronized (pageReplacementStrategy) {
            pageReplacementStrategy.pid2page.forEach((pageId, page) -> {
                if (page.isDirty() != null && page.isDirty().equals(tid)) {
                    try {
                        pageReplacementStrategy.reloadPageFromDbFile(pageId);
                    } catch (DbException e) {
                        throw new RuntimeException(e);
                    }
                }
            });
        }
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
        synchronized (pageReplacementStrategy.pid2page) {
            for (PageId pid : pageReplacementStrategy.pid2page.keySet()) {
                // 刷新页面
                flushPage(pid);
            }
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
        if (pid instanceof BTreePageId && (((BTreePageId) pid).pgcateg() == BTreePageId.ROOT_PTR)) {
            System.out.println("bug");
        }
        if (pid != null) {
            pageReplacementStrategy.removePage(pid);
        }
    }

    /**
     * 将特定页面刷新到磁盘，TODO:不会从缓存池中删除该页面，从缓存池删除页面的方法只能调用evictPage()
     *
     * @param pid 指示要刷新页面的ID
     * @throws IOException
     */
    private synchronized void flushPage(PageId pid) {
        Page page = pageReplacementStrategy.getPage(pid);
        if (page.isDirty() != null) {
            // 记录日志
            try {
                Database.getLogFile().logWrite(page.isDirty(), page.getBeforeImage(), page);
                Database.getLogFile().force();
            } catch (IOException e) {
                throw new RuntimeException(e);
            }
            // 获取数据库文件
            DbFile dbFile = Database.getCatalog().getDatabaseFile(pid.getTableId());
            try {
                dbFile.writePage(page);
            } catch (IOException e) {
                throw new RuntimeException(e);
            }
            page.markDirty(false, null);
        }
    }

    /**
     * 将指定事务的所有页面写入磁盘。
     *
     * @param tid 事务ID
     */
    public synchronized void flushPages(TransactionId tid) {
        // 遍历所有页面
        synchronized (pageReplacementStrategy.pid2page) {
            for (PageId pid : pageReplacementStrategy.pid2page.keySet()) {
                Page page = pageReplacementStrategy.getPage(pid);
                if (page.isDirty() == tid) {
                    // 刷新页面，TODO:这里不能之间调用flushPage(PageId pid)方法，因为还需要设置页面镜像
                    Page beforeImage = page.getBeforeImage();
                    try {
                        Database.getLogFile().logWrite(tid, beforeImage, page);
                        Database.getLogFile().force();
                        Database.getCatalog().getDatabaseFile(pid.getTableId()).writePage(page);
                    }catch (IOException e) {
                        throw new RuntimeException(e);
                    }
                    // TODO:因为事务提交时，该事务涉及的页面就一定是最新版本的，一定不会回滚，则旧版本数据一定没用了，需要重新设置页面镜像。这也防止了非法情况获取对应页面的老版本数据
                    page.setBeforeImage();
                }
            }
        }
    }

    /**
     * 放弃缓冲池中的页面，将页面刷新到磁盘，以确保在磁盘上更新脏页。
     * <p>
     * TODO:根据lab4文档2.6小节Implementing NO STEAL的要求，我们不能驱逐被未提交事务的脏页，需要通过{@link simpledb.systemtest.TransactionTest#testAllDirtyFails()}测试
     * <p>
     * 待定:
     *  todo:现在lab6有日志模块，可以进行回滚，我们可以驱逐未提交的脏页，即磁盘上可以存在uncommitted数据。如果需要回滚，则回滚到未提交前的状态即可。但可能通过不了相关测试，比如{@link simpledb.systemtest.TransactionTest#testAllDirtyFails()}
     * <p>
     * TODO:
     *  在数据库中会常见steal和force这两个单词，详解如下:
     *  1.steal/no-steal策略:
     *      steal/no-steal主要决定了磁盘上是否会包含uncommitted的数据。
     *      如果是steal策略，那么此时磁盘上就可能包含uncommitted的数据，因此系统需要记录undo log，以防事务abort时进行回滚（roll-back）。
     *      如果是no steal策略，就表示磁盘上不会存在uncommitted数据，因此无需回滚操作，也就无需记录undo log。
     *  2.force/no-force策略:
     *      force/no-force主要决定了磁盘上是否会不包含已经committed的数据。。
     *      force策略表示事务在committed之后必须将所有更新立刻持久化到磁盘，这样会导致磁盘发生很多小的写操作（更可能是随机写）。
     *      no-force表示事务在committed之后可以不立即持久化到磁盘，这样可以缓存很多的更新批量持久化到磁盘，这样可以降低磁盘操作次数（提升顺序写），但是如果committed之后发生crash，那么此时已经committed的事务数据将会丢失（因为还没有持久化到磁盘），因此系统需要记录redo log，在系统重启时候进行前滚（roll-forward）操作。
     *  3.现状
     *      现在DBMS常用的是steal/no-force策略，因此一般都需要记录redo log和undo log。
     *      这样可以获得较快的运行时性能，代价就是在数据库恢复（recovery）的时候需要做很多的事情，增大了系统重启的时间。
     * <p>
     * 参考链接:https://blog.csdn.net/Singularinty/article/details/80747290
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
         * 缓冲池中存储页面的哈希表
         */
        protected Map<PageId, Page> pid2page;

        /**
         * 缓冲池的容量
         */
        protected int capacity;

        public PageReplacementStrategy(int capacity) {
            this.capacity = capacity;
            this.pid2page = new ConcurrentHashMap<>(capacity);
        }

        /**
         * 获取页面
         *
         * @param pageId
         * @return
         */
        public Page getPage(PageId pageId) {
            return pid2page.get(pageId);
        }

        /**
         * 从数据库文件中加载页面
         *
         * @param pid 页面id
         * @return
         */
        public Page loadPageFromDbFile(PageId pid) throws DbException {
            // 未命中，访问磁盘加载页面并缓存
            DbFile dbFile = Database.getCatalog().getDatabaseFile(pid.getTableId());
            Page newPage = dbFile.readPage(pid);
            putPage(pid, newPage);
            return newPage;
        }

        /**
         * 重新从数据库文件中加载页面
         *
         * @param pid 页面id
         * @return
         */
        public Page reloadPageFromDbFile(PageId pid) throws DbException {
            // 未命中，访问磁盘加载页面并缓存
            DbFile dbFile = Database.getCatalog().getDatabaseFile(pid.getTableId());
            Page page = dbFile.readPage(pid);
            reloadPage(pid, page);
            return page;
        }

        /**
         * 重新加载页面到缓冲池的实际发生动作
         *
         * @param pageId
         * @param page
         */
        public abstract void reloadPage(PageId pageId, Page page);

        /**
         * 将页面放入缓冲池
         *
         * @param pageId
         * @return
         */
        public Page putPage(PageId pageId, Page page) throws DbException {
            // 先逐出页面，后添加页面
            // 因为不同策略有限定长度的缓存容器(缓存其他信息)，需要先逐出页面，为缓存容器腾出空间，再添加页面
            Page oldPage = null;
            if (pid2page.size() >= capacity) {
                // 逐出页面
                oldPage = evictPage();
            }
            doPutPage(pageId, page);
            return oldPage;
        }

        /**
         * 添加页面到缓冲池的实际发生动作，此为抽象方法，
         *
         * @param pageId
         * @param page
         */
        public abstract void doPutPage(PageId pageId, Page page);

        /**
         * 删除指定页面
         *
         * @param pid
         */
        protected void removePage(PageId pid) {
            pid2page.remove(pid);
        }

        /**
         * 逐出页面
         * <p>
         * TODO:根据lab4文档2.6小节Implementing NO STEAL的要求，我们不能驱逐被未提交事务的脏页，需要通过{@link simpledb.systemtest.TransactionTest#testAllDirtyFails()}测试
         * <p>
         * 待定:
         * todo:现在lab6有日志模块，可以进行回滚，我们可以驱逐未提交的脏页，即磁盘上可以存在uncommitted数据。如果需要回滚，则回滚到未提交前的状态即可。但可能通过不了相关测试，比如{@link simpledb.systemtest.TransactionTest#testAllDirtyFails()}
         */
        public abstract Page evictPage() throws DbException;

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
        List<Page> pageQueue;

        private FIFOStrategy(int capacity) {
            super(capacity);
            pageQueue = new ArrayList<>(capacity);
        }

        @Override
        public void reloadPage(PageId pageId, Page page) {
            // 更新哈希表中的对象
            synchronized (pid2page) {
                pid2page.put(pageId, page);
            }
            // 更新队列中的对象
            synchronized (pageQueue) {
                for (int i = 0; i <= pageQueue.size() - 1; i++) {
                    if (pageQueue.get(i).getId().equals(pageId)) {
                        pageQueue.set(i, page);
                        return;
                    }
                }
            }
        }

        @Override
        public void doPutPage(PageId pageId, Page page) {
            // 添加页面到缓冲池
            synchronized (pid2page) {
                pid2page.put(pageId, page);
            }
            // 将页面添加到队列中
            synchronized (pageQueue) {
                pageQueue.add(page);
            }
        }

        @Override
        public void removePage(PageId pid) {
            super.removePage(pid);
            synchronized (pageQueue) {
                pageQueue.removeIf(page -> page.getId().equals(pid));
            }
        }

        @Override
        public Page evictPage() throws DbException {
            if (pageQueue.isEmpty()) {
                return null;
            }

            synchronized (pageQueue) {
                if (pageQueue.size() < capacity) {
                    return null;
                }
                // 选择队列中的从最开始进行搜素，并将其从队列中删除
                for (Page page : pageQueue) {
                    if (page.isDirty() == null) {
                        // 从缓冲池中删除页面
                        pid2page.remove(page.getId());
                        // 从队列中删除页面
                        pageQueue.remove(page);
                        return page;
                    }
                }
            }
            throw new DbException("Cannot evict any page");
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

        private LRUStrategy(int capacity) {
            super(capacity);
            lruCache = new LRUCache<>(capacity);
        }

        @Override
        public void reloadPage(PageId pageId, Page page) {
            // 更新哈希表中的对象
            synchronized (pid2page) {
                pid2page.put(pageId, page);
            }
            // 更新LRUCache中的对象
            synchronized (lruCache) {
                lruCache.update(pageId, page);
            }
        }

        @Override
        public void doPutPage(PageId pageId, Page page) {
            // 添加页面到缓冲池
            synchronized (pid2page) {
                pid2page.put(pageId, page);
            }
            // 将页面添加到lru缓存中
            synchronized (lruCache) {
                lruCache.put(pageId, page);
            }
        }

        @Override
        public void removePage(PageId pid) {
            super.removePage(pid);
            synchronized (lruCache) {
                lruCache.remove(pid);
            }
        }

        // TODO:根据lab4文档2.6小节Implementing NO STEAL需求，我们不能驱逐被一个未提交事务持有锁的脏页(之前理解有误，编码实现有误，另一个意思就是我们可以驱逐被锁住的干净页面)
        @Override
        public Page evictPage() throws DbException {
            if (lruCache.size < capacity) {
                return null;
            }

            synchronized (lruCache) {
                if (lruCache.size < capacity) {
                    return null;
                }

                // 从LRUCache中双链表的尾部开始遍历页面
                LRUCache<PageId, Page>.DLinkedNode node = lruCache.tail.prev;
                while (node != lruCache.head) {
                    if (node.value.isDirty() == null) {
                        // 从缓冲池中删除页面
                        pid2page.remove(node.key);
                        // 从LRUCache中删除页面
                        lruCache.removeNode(node);
                        return node.value;
                    }
                    node = node.prev;
                }
            }
            throw new DbException("Cannot evict any page");
        }

        @Override
        protected void markPage(PageId pageId) {
            // TODO:因为LRUCache的get方法会自动将对应结点移动到头部，所以这里不需要再调用moveToHead方法，不需要其他操作
            synchronized (lruCache) {
                lruCache.get(pageId);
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

            private HistoryRecord(Page page, Integer count) {
                this.page = page;
                this.count = count;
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

        private LRUKStrategy(int numPages) {
            super(numPages);
            kCache = new LRUCache<>(numPages);
            historyCache = new LRUCache<>(numPages);
        }

        @Override
        public void reloadPage(PageId pageId, Page page) {
            // 更新哈希表中的对象
            synchronized (pid2page) {
                pid2page.put(pageId, page);
            }
            // 更新LRUCache中的对象
            // 首先从kCache缓存中获取页面，如果不存在，则从historyCache缓存中获取页面
            synchronized (kCache) {
                LRUCache<PageId, Page>.DLinkedNode node = kCache.cache.get(pageId);
                if (node != null) {
                    node.value = page;
                    return;
                }
            }
            synchronized (historyCache) {
                LRUCache<PageId, HistoryRecord>.DLinkedNode node = historyCache.cache.get(pageId);
                if (node != null) {
                    HistoryRecord historyRecord = node.value;
                    historyRecord.page = page;
                }
            }
        }

        @Override
        public void doPutPage(PageId pageId, Page page) {
            // 添加页面到缓冲池
            synchronized (pid2page) {
                pid2page.put(pageId, page);
            }
            // 首先将页面添加到历史记录缓存中
            synchronized (historyCache) {
                historyCache.put(pageId, new HistoryRecord(page));
            }
        }

        @Override
        public void removePage(PageId pid) {
            super.removePage(pid);
            synchronized (kCache) {
                kCache.remove(pid);
            }
            synchronized (historyCache) {
                historyCache.remove(pid);
            }
        }

        // TODO:根据lab4文档2.6小节Implementing NO STEAL需求，我们不能驱逐被一个未提交事务持有锁的脏页(之前理解有误，编码实现有误，另一个意思就是我们可以驱逐被锁住的干净页面)
        @Override
        public Page evictPage() throws DbException {
            // 如果kCache和historyCache都为空，则返回null
            if (kCache.size + historyCache.size < capacity) {
                return null;
            }

            // 优先从historyCache中选择页面
            synchronized (historyCache) {
                if (historyCache.size > 0) {
                    // 从LRUCache中双链表的尾部开始遍历页面
                    LRUCache<PageId, HistoryRecord>.DLinkedNode node = historyCache.tail.prev;
                    while (node != historyCache.head) {
                        if (node.value.page.isDirty() == null) {
                            // 从缓冲池中删除页面
                            pid2page.remove(node.key);
                            // 从LRUCache中删除页面
                            historyCache.removeNode(node);
                            return node.value.page;
                        }
                        node = node.prev;
                    }
                }
            }

            // 优先从historyCache中选择页面
            synchronized (kCache) {
                if (kCache.size > 0) {
                    // 从LRUCache中双链表的尾部开始遍历页面
                    LRUCache<PageId, Page>.DLinkedNode node = kCache.tail.prev;
                    while (node != kCache.head) {
                        if (node.value.isDirty() == null) {
                            // 从缓冲池中删除页面
                            pid2page.remove(node.key);
                            // 从LRUCache中删除页面
                            kCache.removeNode(node);
                            return node.value;
                        }
                        node = node.prev;
                    }
                }
            }
            throw new DbException("Cannot evict any page");
        }

        @Override
        protected void markPage(PageId pageId) {
            // TODO:因为LRUCache的get方法会自动将对应结点移动到头部，所以这里不需要再调用moveToHead方法，不需要其他操作
            // 首先从kCache缓存中获取页面，如果不存在，则从historyCache缓存中获取页面
            Page page = null;
            synchronized (kCache) {
                page = kCache.get(pageId);
            }

            if (page == null) {
                // 如果kCache中不存在，则从historyCache中获取页面
                synchronized (historyCache) {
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
                }
            } else {
                // TODO:如果kCache中存在，则不需要做任何操作，因为LRUCache的get方法会自动将对应结点移动到头部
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

        private LFUStrategy(int capacity) {
            super(capacity);
            cache = new LFUCache<>(capacity);
        }

        @Override
        public void reloadPage(PageId pageId, Page page) {
            // 更新哈希表中的对象
            synchronized (pid2page) {
                pid2page.put(pageId, page);
            }
            // 更新LFUCache中的对象
            cache.update(pageId, page);
        }

        @Override
        public void doPutPage(PageId pageId, Page page) {
            // 添加页面到缓冲池
            synchronized (pid2page) {
                pid2page.put(pageId, page);
            }
            // 将页面添加到缓存中
            synchronized (cache) {
                cache.put(pageId, page);
            }
        }

        @Override
        public void removePage(PageId pid) {
            super.removePage(pid);
            synchronized (cache) {
                LFUCache<PageId, Page>.Node node = cache.keyTable.remove(pid);
                if (node == null) {
                    return;
                }
                cache.freqTable.get(node.freq).removeNode(node);
            }
        }

        // TODO:根据lab4文档2.6小节Implementing NO STEAL需求，我们不能驱逐被一个未提交事务持有锁的脏页(之前理解有误，编码实现有误，另一个意思就是我们可以驱逐被锁住的干净页面)
        @Override
        public Page evictPage() throws DbException {
            if (cache.keyTable.size() < capacity) {
                return null;
            }

            // 优先从historyCache中选择页面
            synchronized (cache) {
                if (cache.keyTable.size() > 0) {
                    for (Integer freq = cache.minFreq; freq <= cache.maxFreq; freq++) {
                        // 选择访问频次最少的页面，并将其从策略缓存中删除
                        LFUCache<PageId, Page>.DoublyLinkedList doublyLinkedList = cache.freqTable.get(freq);
                        if (doublyLinkedList == null || doublyLinkedList.size == 0) {
                            continue;
                        }
                        LFUCache<PageId, Page>.Node node = doublyLinkedList.getTail();
                        while (node != doublyLinkedList.dummyHead) {
                            if (node.val.isDirty() == null) {
                                // 从缓冲池中删除页面
                                pid2page.remove(node.key);
                                // 从LFUCache中删除页面
                                cache.keyTable.remove(node.key);
                                doublyLinkedList.removeNode(node);
                                // 特殊处理该缓存策略
                                if (doublyLinkedList.size == 0 && freq == cache.minFreq) {
                                    cache.freqTable.remove(freq);
                                    cache.minFreq++;
                                }
                                return node.val;
                            }
                            node = node.prev;
                        }
                    }
                }
            }
            throw new DbException("Cannot evict any page");
        }

        @Override
        protected void markPage(PageId pageId) {
            // TODO:因为LRUCache的get方法会自动将对应结点移动到头部，所以这里不需要再调用moveToHead方法，不需要其他操作
            synchronized (cache) {
                cache.get(pageId);
            }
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
                // 将结点添加到双链表头部
                newNode.prev = head;
                newNode.next = head.next;
                head.next.prev = newNode;
                head.next = newNode;
                ++size;
                if (size > capacity) {
                    // 如果超出容量，删除双向链表的尾部节点
                    removeTail();
                }
            } else {
                // 如果 key 存在，先通过哈希表定位，再修改 value，并移到头部
                node.value = value;
                moveToHead(node);
            }
        }

        // 删除方法
        public V remove(K key) {
            DLinkedNode node = cache.get(key);
            if (node != null) {
                // 如果 key 存在，从双链表和哈希表中删除对应的结点
                // 删除双向链表中的结点
                node.prev.next = node.next;
                node.next.prev = node.prev;
                // 删除哈希表中的结点
                cache.remove(key);
                // 更新缓存的大小
                size--;
                return node.value;
            }
            return null;
        }

        // TODO:直接修改对应对象，不会影响结点的顺序
        public void update(K key, V value) {
            DLinkedNode node = cache.get(key);
            if (node != null) {
                node.value = value;
            }
        }

        private void addToHead(DLinkedNode node) {
            // 将结点添加到双链表头部
            node.prev = head;
            node.next = head.next;
            head.next.prev = node;
            head.next = node;
            // 添加到哈希表中
            cache.put(node.key, node);
            // 更新缓存的大小
            size++;
        }

        private void removeNode(DLinkedNode node) {
            // 从双链表中删除结点
            node.prev.next = node.next;
            node.next.prev = node.prev;
            // 从哈希表中删除结点
            cache.remove(node.key);
            // 更新缓存的大小
            size--;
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

    // 该类参考力扣题目460.LFU缓存:https://leetcode.cn/problems/lfu-cache
    private class LFUCache<K, V> {
        /**
         * 缓存中的最小频率
         */
        Integer minFreq;
        /**
         * 缓存中的最大频率
         */
        Integer maxFreq;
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
            this.minFreq = 0;
            this.maxFreq = 0;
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
            freqTable.get(freq).removeNode(node);
            // 如果当前链表为空，我们需要在哈希表中删除，且更新minFreq
            if (freqTable.get(freq).size == 0) {
                freqTable.remove(freq);
                if (minFreq == freq) {
                    minFreq += 1;
                }
            }
            // 插入到 freq + 1 中
            maxFreq = Math.max(maxFreq, freq + 1);
            Node newNode = new Node(key, val, freq + 1);
            DoublyLinkedList list = freqTable.getOrDefault(freq + 1, new DoublyLinkedList());
            list.addFirst(newNode);
            freqTable.put(freq + 1, list);
            keyTable.put(key, newNode);
            return val;
        }

        public void put(K key, V value) {
            if (keyTable.size() >= capacity) {
                return;
            }
            if (!keyTable.containsKey(key)) {
//                // TODO:在本项目中实际执行LFUCache#put方法，应该是不会执行下面的if内部语句的代码
//                if (keyTable.size() == capacity) {
//                    // 通过 minFreq 拿到 freqTable[minFreq] 链表的末尾节点
//                    Node node = freqTable.get(minFreq).getTail();
//                    keyTable.remove(node.key);
//                    freqTable.get(minFreq).removeNode(node);
//                    if (freqTable.get(minFreq).size == 0) {
//                        freqTable.remove(minFreq);
//                    }
//                }
                minFreq = 1;
                maxFreq = Math.max(maxFreq, 1);
                Node newNode = new Node(key, value, 1);
                DoublyLinkedList list = freqTable.getOrDefault(1, new DoublyLinkedList());
                list.addFirst(newNode);
                freqTable.put(1, list);
                keyTable.put(key, newNode);
            } else {
                // 与 get 操作基本一致，除了需要更新缓存的值
                Node node = keyTable.get(key);
                int freq = node.freq;
                freqTable.get(freq).removeNode(node);
                if (freqTable.get(freq).size == 0) {
                    freqTable.remove(freq);
                    if (minFreq == freq) {
                        minFreq += 1;
                    }
                }
                maxFreq = Math.max(maxFreq, freq + 1);
                Node newNode = new Node(key, value, freq + 1);
                DoublyLinkedList list = freqTable.getOrDefault(freq + 1, new DoublyLinkedList());
                list.addFirst(newNode);
                freqTable.put(freq + 1, list);
                keyTable.put(key, newNode);
            }
        }

        // TODO:直接修改对应对象，不会影响结点的顺序
        public void update(K key, V value) {
            Node node = keyTable.get(key);
            if (node != null) {
                node.val = value;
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

            public void removeNode(Node node) {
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
