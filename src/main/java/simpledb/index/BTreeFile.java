package simpledb.index;

import java.io.*;
import java.util.*;

import simpledb.common.Database;
import simpledb.common.Permissions;
import simpledb.execution.IndexPredicate;
import simpledb.execution.Predicate.Op;
import simpledb.common.DbException;
import simpledb.common.Debug;
import simpledb.index.enums.BtreeFileOp;
import simpledb.storage.*;
import simpledb.transaction.TransactionAbortedException;
import simpledb.transaction.TransactionId;

/**
 * todo:B+树相关加解锁逻辑并未严格按照 CMU 15-445 课程实现，还是存在一些问题，待完善。
 * BTreeFile 是 DbFile 的一个实现，用于存储 B+ 树。
 * 具体来说，它存储了一个指向根页面的指针，一组内部页面，以及一组叶子页面，这些页面按顺序存储了一组元组。
 * BTreeFile 与 BTreeLeafPage、BTreeInternalPage 和 BTreeRootPtrPage 密切协作。
 * 这些页面的格式在它们各自的构造函数中有描述。
 *
 * @see BTreeLeafPage#BTreeLeafPage
 * @see BTreeInternalPage#BTreeInternalPage
 * @see BTreeHeaderPage#BTreeHeaderPage
 * @see BTreeRootPtrPage#BTreeRootPtrPage
 */
public class BTreeFile implements DbFile {

    private final File f;
    private final TupleDesc td;
    private final int tableid;
    private final int keyField;

    /**
     * 构造一个由指定文件支持的 B+ 树文件。
     *
     * @param f   - 用于存储此 B+ 树文件的磁盘备份存储的文件
     * @param key - 索引所基于的字段
     * @param td  - 文件中元组的元组描述符
     */
    public BTreeFile(File f, int key, TupleDesc td) {
        this.f = f;
        this.tableid = f.getAbsoluteFile().hashCode();
        this.keyField = key;
        this.td = td;
    }

    /**
     * 返回磁盘上支持这个BTreeFile的文件。
     */
    public File getFile() {
        return f;
    }

    /**
     * 返回唯一标识此 BTreeFile 的 ID。
     * 实现说明：
     * 你需要在某处生成这个表ID，并确保每个 BTreeFile 都有一个"唯一ID"，并且对于特定的 BTreeFile 总是返回相同的值。
     * 我们建议对 BTreeFile 底层文件的绝对文件名进行哈希处理，即使用 f.getAbsoluteFile().hashCode()。
     *
     * @return 唯一标识此 BTreeFile 的 ID。
     */
    public int getId() {
        return tableid;
    }

    /**
     * 返回存储在这个DbFile中的表的元组描述符。
     *
     * @return 这个DbFile的元组描述符。
     */
    public TupleDesc getTupleDesc() {
        return td;
    }

    /**
     * 从磁盘文件中读取一个页面。
     * 这个方法不应该被直接调用，而应该通过 BufferPool 的 getPage() 方法来调用。
     *
     * @param pid - 要从磁盘读取的页面的id
     * @return 从磁盘内容构造的页面
     */
    public Page readPage(PageId pid) {
        BTreePageId id = (BTreePageId) pid;

        try (BufferedInputStream bis = new BufferedInputStream(new FileInputStream(f))) {
            if (id.pgcateg() == BTreePageId.ROOT_PTR) {
                byte[] pageBuf = new byte[BTreeRootPtrPage.getPageSize()];
                int retval = bis.read(pageBuf, 0, BTreeRootPtrPage.getPageSize());
                if (retval == -1) {
                    throw new IllegalArgumentException("Read past end of table");
                }
                if (retval < BTreeRootPtrPage.getPageSize()) {
                    throw new IllegalArgumentException("Unable to read "
                            + BTreeRootPtrPage.getPageSize() + " bytes from BTreeFile");
                }
                Debug.log(1, "BTreeFile.readPage: read page %d", id.getPageNumber());
                return new BTreeRootPtrPage(id, pageBuf);
            } else {
                byte[] pageBuf = new byte[BufferPool.getPageSize()];
                if (bis.skip(BTreeRootPtrPage.getPageSize() + (long) (id.getPageNumber() - 1) * BufferPool.getPageSize()) !=
                        BTreeRootPtrPage.getPageSize() + (long) (id.getPageNumber() - 1) * BufferPool.getPageSize()) {
                    throw new IllegalArgumentException(
                            "Unable to seek to correct place in BTreeFile");
                }
                int retval = bis.read(pageBuf, 0, BufferPool.getPageSize());
                if (retval == -1) {
                    throw new IllegalArgumentException("Read past end of table");
                }
                if (retval < BufferPool.getPageSize()) {
                    throw new IllegalArgumentException("Unable to read "
                            + BufferPool.getPageSize() + " bytes from BTreeFile");
                }
                Debug.log(1, "BTreeFile.readPage: read page %d", id.getPageNumber());
                if (id.pgcateg() == BTreePageId.INTERNAL) {
                    return new BTreeInternalPage(id, pageBuf, keyField);
                } else if (id.pgcateg() == BTreePageId.LEAF) {
                    return new BTreeLeafPage(id, pageBuf, keyField);
                } else { // id.pgcateg() == BTreePageId.HEADER
                    return new BTreeHeaderPage(id, pageBuf);
                }
            }
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
        // 成功或错误时关闭文件
        // 忽略关闭文件时的失败
    }

    /**
     * 将页面写入磁盘。
     * 这个方法不应该被直接调用，而应该在页面被刷新到磁盘时由 BufferPool 调用。
     *
     * @param page - 要写入磁盘的页面
     */
    public void writePage(Page page) throws IOException {
        BTreePageId id = (BTreePageId) page.getId();

        byte[] data = page.getPageData();
        RandomAccessFile rf = new RandomAccessFile(f, "rw");
        if (id.pgcateg() == BTreePageId.ROOT_PTR) {
            rf.write(data);
            rf.close();
        } else {
            rf.seek(BTreeRootPtrPage.getPageSize() + (long) (page.getId().getPageNumber() - 1) * BufferPool.getPageSize());
            rf.write(data);
            rf.close();
        }
    }

    /**
     * 返回这个BTreeFile中的页面数量。
     */
    public int numPages() {
        // 排除了根指针页面进行计算，根指针页面大小固定，远小于其他页面，且在文件中唯一存在。我们只需要计算其他页面的数量
        return (int) ((f.length() - BTreeRootPtrPage.getPageSize()) / BufferPool.getPageSize());
    }

    /**
     * 返回此 B+ 树索引所基于的字段的索引
     */
    public int keyField() {
        return keyField;
    }

    /**
     * TODO:官方方法
     * 递归函数，用于查找并锁定 B+ 树中对应于可能包含键字段 f 的最左叶子页面。
     * 它以 READ_ONLY 权限锁定通向叶子节点路径上的所有内部节点，并以 perm 权限锁定叶子节点。
     * <p>
     * 如果 f 为空，它会查找最左边的叶子页面 -- 用于迭代器
     *
     * @param tid        - 事务id
     * @param dirtypages - 应该用所有新的脏页更新的脏页列表
     * @param pid        - 当前正在搜索的页面
     * @param perm       - 用于锁定叶子页面的权限
     * @param f          - 要搜索的字段
     * @return 可能包含键字段 f 的最左叶子页面
     */
    private BTreeLeafPage findLeafPage(TransactionId tid, Map<PageId, Page> dirtypages, BTreePageId pid, Permissions perm, Field f) throws DbException, TransactionAbortedException {
        switch (pid.pgcateg()) {
            case BTreePageId.LEAF:
                return (BTreeLeafPage) getPage(tid, dirtypages, pid, perm);
            case BTreePageId.INTERNAL:
                BTreeInternalPage page = (BTreeInternalPage) getPage(tid, dirtypages, pid, Permissions.READ_ONLY);
                Iterator<BTreeEntry> iter = page.iterator();
                if (iter == null || !iter.hasNext())
                    throw new DbException("No that Entry!");
                if (f == null) {
                    // TODO:寻找最左侧的叶子页面
                    return findLeafPage(tid, dirtypages, iter.next().getLeftChild(), perm, f);
                }
                BTreeEntry entry = null;
                while (iter.hasNext()) {
                    entry = iter.next();
                    /**
                     * TODO:
                     *  疑惑:既然这里的B+树可以存在重复键key，内部结点某个entry左右两侧都可能出现重复键key，为啥这里不用判断左侧页面的是否一定包含key
                     *  可能的答案:这里的方法是获取可能包含键字段 f 的最左叶子页面，如果该页面没有对应key，我们可以从此处叶子结点继续顺序遍历找到对应的key
                     */
                    if (entry.getKey().compare(Op.GREATER_THAN_OR_EQ, f)) {
                        return findLeafPage(tid, dirtypages, entry.getLeftChild(), perm, f);
                    }
                }
                return findLeafPage(tid, dirtypages, entry.getRightChild(), perm, f);
            case BTreePageId.HEADER:
            case BTreePageId.ROOT_PTR:
            default:
                throw new DbException("not valid page");
        }
    }

    /**
     * TODO:官方方法
     * 查找叶子页面的便捷方法，用于没有 dirtypages HashMap 的情况。
     * 被 BTreeFile 迭代器使用。
     *
     * @param tid - 事务id
     * @param pid - 当前正在搜索的页面
     * @param f   - 要搜索的字段
     * @return 可能包含键字段 f 的最左叶子页面
     * @see #findLeafPage(TransactionId, Map, BTreePageId, Permissions, Field)
     */
    BTreeLeafPage findLeafPage(TransactionId tid, BTreePageId pid, Field f) throws DbException, TransactionAbortedException {
        return findLeafPage(tid, new HashMap<>(), pid, Permissions.READ_ONLY, f);
    }

    /**
     * TODO:自己改造的方法
     * 递归函数，用于查找并锁定 B+ 树中对应于可能包含键字段 f 的最左叶子页面。
     * 它以 READ_ONLY 权限锁定通向叶子节点路径上的所有内部节点，并以 perm 权限锁定叶子节点。
     * <p>
     * 如果 f 为空，它会查找最左边的叶子页面 -- 用于迭代器
     *
     * @param tid        - 事务id
     * @param dirtypages - 应该用所有新的脏页更新的脏页列表
     * @param pid        - 当前正在搜索的页面
     * @param perm       - 用于锁定叶子页面的权限
     * @param f          - 要搜索的字段
     * @param parent     - 查找过程中所用的父结点页面
     * @param op         - 对应的操作
     * @return 可能包含键字段 f 的最左叶子页面
     */
    private BTreeLeafPage findLeafPage(TransactionId tid, Map<PageId, Page> dirtypages, BTreePageId pid, Permissions perm, Field f, Page parent, BtreeFileOp op) throws DbException, TransactionAbortedException {
        switch (pid.pgcateg()) {
            case BTreePageId.LEAF:
                BTreeLeafPage leafPage = (BTreeLeafPage) getPage(tid, dirtypages, pid, perm);
                if (parent != null) {
                    switch (op) {
                        case SEARCH:
                            Database.getBufferPool().unsafeReleasePage(tid, parent.getId());
                            break;
                        case INSERT:
                            if (leafPage.getNumEmptySlots() >= 0) {
                                Database.getBufferPool().unsafeReleasePage(tid, parent.getId());
                            }
                            break;
                        case DELETE:
                            int maxEmptySlots = leafPage.getMaxTuples() - leafPage.getMaxTuples() / 2;
                            if (leafPage.getNumEmptySlots() <= maxEmptySlots) {
                                Database.getBufferPool().unsafeReleasePage(tid, parent.getId());
                            }
                            break;
                    }
                }
                return leafPage;
            case BTreePageId.INTERNAL:
                BTreeInternalPage page = (BTreeInternalPage) getPage(tid, dirtypages, pid, Permissions.READ_ONLY);
                if (parent != null) {
                    switch (op) {
                        case SEARCH:
                            Database.getBufferPool().unsafeReleasePage(tid, parent.getId());
                            break;
                        case INSERT:
                            Database.getBufferPool().unsafeReleasePage(tid, parent.getId());
                            break;
                        case DELETE:
                            Database.getBufferPool().unsafeReleasePage(tid, parent.getId());
                            break;
                    }
                }
                Iterator<BTreeEntry> iter = page.iterator();
                if (iter == null || !iter.hasNext())
                    throw new DbException("No that Entry!");
                if (f == null) {
                    // TODO:寻找最左侧的叶子页面
                    return findLeafPage(tid, dirtypages, iter.next().getLeftChild(), perm, f, page, op);
                }
                BTreeEntry entry = null;
                while (iter.hasNext()) {
                    entry = iter.next();
                    /**
                     * TODO:
                     *  疑惑:既然这里的B+树可以存在重复键key，内部结点某个entry左右两侧都可能出现重复键key，为啥这里不用判断左侧页面的是否一定包含key
                     *  可能的答案:这里的方法是获取可能包含键字段 f 的最左叶子页面，如果该页面没有对应key，我们可以从此处叶子结点继续顺序遍历找到对应的key
                     */
                    if (entry.getKey().compare(Op.GREATER_THAN_OR_EQ, f)) {
                        return findLeafPage(tid, dirtypages, entry.getLeftChild(), perm, f, page, op);
                    }
                }
                return findLeafPage(tid, dirtypages, entry.getRightChild(), perm, f, page, op);
            case BTreePageId.HEADER:
            case BTreePageId.ROOT_PTR:
            default:
                throw new DbException("not valid page");
        }
    }

    /**
     * TODO:自己改造的方法
     * 查找叶子页面的便捷方法，用于没有 dirtypages HashMap 的情况。
     * 被 BTreeFile 迭代器使用。
     *
     * @param tid - 事务id
     * @param pid - 当前正在搜索的页面
     * @param f   - 要搜索的字段
     * @return 可能包含键字段 f 的最左叶子页面
     * @see #findLeafPage(TransactionId, Map, BTreePageId, Permissions, Field)
     */
    BTreeLeafPage findLeafPage(TransactionId tid, BTreePageId pid, Field f, Page parent, BtreeFileOp op) throws DbException, TransactionAbortedException {
        return findLeafPage(tid, new HashMap<>(), pid, Permissions.READ_ONLY, f, parent, op);
    }

    /**
     * 分裂叶子页面以为新元组腾出空间，并根据需要递归分裂父节点以容纳新条目。
     * 新条目的键应该与右侧页面中第一个元组的键字段匹配（该键被"复制上移"），子指针指向分裂产生的两个叶子页面。根据需要更新兄弟指针和父指针。
     * <p>
     * 返回应该插入键字段为"field"的新元组的叶子页面。
     *
     * @param tid        - 事务id
     * @param dirtypages - 应该用所有新的脏页更新的脏页列表
     * @param page       - 要分裂的叶子页面
     * @param field      - 分裂完成后要插入的元组的键字段。需要知道返回两个页面中的哪一个。
     * @return 应该插入新元组的叶子页面
     * @throws DbException
     * @throws IOException
     * @throws TransactionAbortedException
     * @see #getParentWithEmptySlots(TransactionId, Map, BTreePageId, Field)
     */
    public BTreeLeafPage splitLeafPage(TransactionId tid, Map<PageId, Page> dirtypages, BTreeLeafPage page, Field field) throws DbException, IOException, TransactionAbortedException {
        /**
         * 通过在现有页面的右侧添加一个新页面并将一半的元组移动到新页面来分裂叶子页面。
         * 将中间键复制到父页面中，并根据需要递归分裂父页面以容纳新条目。
         * getParentWithEmptySlots()在这里会很有用。
         * 不要忘记更新所有受影响的叶子页面的兄弟指针。
         * 返回应该插入具有给定键字段的元组的页面。
         */
        // 创建新的右兄弟页面，目的是将当前页面的一半元组移动到右兄弟页面
        BTreeLeafPage newRightSiblingPage = (BTreeLeafPage) getEmptyPage(tid, dirtypages, BTreePageId.LEAF);
        // 获取当前页面的元组迭代器，通过迭代器将当前页面的一半元组移动到右兄弟页面，TODO:注意这里的迭代器是反向迭代器，能提高处理效率
        Iterator<Tuple> tuples = page.reverseIterator();
        // 获取当前页面的元组数量
        int numsTuple = page.getNumTuples();
        // 元组移动
        for (int i = 0; i < numsTuple / 2; ++i) {
            Tuple tuple = tuples.next();
            page.deleteTuple(tuple);
            newRightSiblingPage.insertTuple(tuple);
        }
        // 维持底层叶子结点页面的双链表结构
        if (page.getRightSiblingId() != null) {
            // 获取当前页面之前的右兄弟页面
            BTreePageId oldRightSiblingPageId = page.getRightSiblingId();
            BTreeLeafPage oldRightSiblingPage = (BTreeLeafPage) getPage(tid, dirtypages, oldRightSiblingPageId, Permissions.READ_WRITE);
            oldRightSiblingPage.setLeftSiblingId(newRightSiblingPage.getId());
            /**
             * 更新脏页，TODO:由于{@link #getPage(TransactionId, Map, BTreePageId, Permissions)方法如果是读写权限，会自动更新脏页，所以这里不需要再更新}
             */
//            dirtypages.put(oldRightSiblingPageId, oldRightSiblingPage);
        }
        newRightSiblingPage.setLeftSiblingId(page.getId());
        newRightSiblingPage.setRightSiblingId(page.getRightSiblingId());
        page.setRightSiblingId(newRightSiblingPage.getId());
        // 获取中间关键字，TODO:注意使用了iterator().next()获取了下一个元组
        Field midKey = newRightSiblingPage.iterator().next().getField(keyField);
        BTreeEntry entry = new BTreeEntry(midKey, page.getId(), newRightSiblingPage.getId());
        // 获取父结点页面
        BTreeInternalPage parentPage = getParentWithEmptySlots(tid, dirtypages, page.getParentId(), midKey);
        // 将中间关键字插入到父结点中
        parentPage.insertEntry(entry);
        // 更新父结点页面的子结点页面的父指针
        updateParentPointers(tid, dirtypages, parentPage);
        /**
         * 更新脏页，TODO:由于{@link #getPage(TransactionId, Map, BTreePageId, Permissions)方法如果是读写权限，会自动更新脏页，所以这里不需要再更新}
         */
//        dirtypages.put(page.getId(), page);
//        dirtypages.put(newRightSiblingPage.getId(), newRightSiblingPage);
//        dirtypages.put(parentPage.getId(), parentPage);
        // 返回应该插入键字段为"field"的新元组的叶子页面，TODO:插入重复元组时选择右侧页面进行插入，只有查询时才选择左侧页面
        return field.compare(Op.GREATER_THAN_OR_EQ, midKey) ? newRightSiblingPage : page;
    }

    /**
     * 分裂内部页面以容纳新条目，并根据需要递归分裂其父页面以容纳新条目。
     * 父页面的新条目应该具有与被分裂的原始内部页面中间键匹配的键（这个键被"推上"到父页面）。
     * 新父条目的子指针应该指向分裂产生的两个内部页面。根据需要更新父指针。
     * <p>
     * 返回应该插入键字段为"field"的条目的内部页面。
     *
     * @param tid        - 事务id
     * @param dirtypages - 应该用所有新的脏页更新的脏页列表
     * @param page       - 要分裂的内部页面
     * @param field      - 分裂完成后要插入的条目的键字段。需要知道返回两个页面中的哪一个。
     * @return 应该插入新条目的内部页面
     * @throws DbException
     * @throws IOException
     * @throws TransactionAbortedException
     * @see #getParentWithEmptySlots(TransactionId, Map, BTreePageId, Field)
     * @see #updateParentPointers(TransactionId, Map, BTreeInternalPage)
     */
    public BTreeInternalPage splitInternalPage(TransactionId tid, Map<PageId, Page> dirtypages, BTreeInternalPage page, Field field) throws DbException, IOException, TransactionAbortedException {
        /**
         * 通过在现有页面的右侧添加一个新页面并将一半的条目移动到新页面来分裂内部页面。
         * 将中间键推上到父页面中，并根据需要递归分裂父页面以容纳新条目。
         * getParentWithEmptySlots()在这里会很有用。不要忘记更新移动到新页面的所有子节点的父指针。
         * updateParentPointers()在这里会很有用。返回应该插入具有给定键字段的条目的页面。
         */
        // 创建新的右兄弟页面，目的是将当前页面的一半元组移动到右兄弟页面
        BTreeInternalPage newRightSiblingPage = (BTreeInternalPage) getEmptyPage(tid, dirtypages, BTreePageId.INTERNAL);
        // 获取当前页面的元组迭代器，通过迭代器将当前页面的一半元组移动到右兄弟页面，TODO:注意这里的迭代器是反向迭代器，能提高处理效率
        Iterator<BTreeEntry> entrys = page.reverseIterator();
        // 获取当前页面的元组数量
        int numsEntry = page.getNumEntries();
        // 条目移动
        for (int i = 0; i < numsEntry / 2; ++i) {
            BTreeEntry entry = entrys.next();
            // TODO:与分裂叶节点不同的是内部节点的单位是Entry，用于唯一标示的则是entry中的RecordId的，而插入操作则会改变RecordId，因此需要先删除后插入
            page.deleteKeyAndRightChild(entry);
            newRightSiblingPage.insertEntry(entry);
        }
        // 获取中间关键字并从当前页面中删除
        BTreeEntry midEntry = entrys.next();
        page.deleteKeyAndRightChild(midEntry);
        Field midKey = midEntry.getKey();
        // 包装插入到父页面的条目
        BTreeEntry newEntry = new BTreeEntry(midKey, page.getId(), newRightSiblingPage.getId());
        // 获取父结点页面
        BTreeInternalPage parentPage = getParentWithEmptySlots(tid, dirtypages, page.getParentId(), midKey);
        // 将中间关键字插入到父结点中
        parentPage.insertEntry(newEntry);
        // 更新相关页面的指针
        updateParentPointers(tid, dirtypages, parentPage);
        updateParentPointers(tid, dirtypages, page);
        updateParentPointers(tid, dirtypages, newRightSiblingPage);
        /**
         * 更新脏页，TODO:由于{@link #getPage(TransactionId, Map, BTreePageId, Permissions)方法如果是读写权限，会自动更新脏页，所以这里不需要再更新}
         */
//        dirtypages.put(page.getId(), page);
//        dirtypages.put(newRightSiblingPage.getId(), newRightSiblingPage);
//        dirtypages.put(parentPage.getId(), parentPage);
        // 返回应该插入键字段为"field"的新元组的叶子页面，TODO:插入重复元组时选择右侧页面进行插入，只有查询时才选择左侧页面
        return field.compare(Op.GREATER_THAN_OR_EQ, midKey) ? newRightSiblingPage : page;
    }

    /**
     * 封装获取父页面以准备接受新条目的过程的方法。
     * 这可能意味着创建一个新页面作为树的新根，如果现有父页面没有空槽则分裂该页面，或者简单地锁定并返回现有的父页面。
     *
     * @param tid        - 事务id
     * @param dirtypages - 应该用所有新的脏页更新的脏页列表
     * @param parentId   - 父页面的id。可能是内部页面或RootPtr页面
     * @param field      - 将要插入的条目的键。在父页面必须分裂以容纳新条目的情况下需要此参数
     * @return 父页面，保证至少有一个空槽
     * @throws DbException
     * @throws IOException
     * @throws TransactionAbortedException
     * @see #splitInternalPage(TransactionId, Map, BTreeInternalPage, Field)
     */
    private BTreeInternalPage getParentWithEmptySlots(TransactionId tid, Map<PageId, Page> dirtypages, BTreePageId parentId, Field field) throws DbException, IOException, TransactionAbortedException {
        BTreeInternalPage parent = null;

        // 如果需要，创建一个父节点，这将成为树的新根
        if (parentId.pgcateg() == BTreePageId.ROOT_PTR) {
            parent = (BTreeInternalPage) getEmptyPage(tid, dirtypages, BTreePageId.INTERNAL);

            // 更新根指针
            BTreeRootPtrPage rootPtr = (BTreeRootPtrPage) getPage(tid, dirtypages, BTreeRootPtrPage.getId(tableid), Permissions.READ_WRITE);
            //保存覆盖前的根页面id
            BTreePageId prevRootId = rootPtr.getRootId();
            rootPtr.setRootId(parent.getId());

            // 更新之前的根节点，使其现在指向这个新的根节点。
            BTreePage prevRootPage = (BTreePage) getPage(tid, dirtypages, prevRootId, Permissions.READ_WRITE);
            prevRootPage.setParentId(parent.getId());
        } else {
            // 锁定父页面
            parent = (BTreeInternalPage) getPage(tid, dirtypages, parentId, Permissions.READ_WRITE);
        }

        // 如果需要，分裂父页面
        if (parent.getNumEmptySlots() == 0) {
            parent = splitInternalPage(tid, dirtypages, parent, field);
        }

        return parent;
    }

    /**
     * 辅助函数，用于更新节点的父指针。
     *
     * @param tid        - 事务id
     * @param dirtypages - 应该用所有新的脏页更新的脏页列表
     * @param pid        - 父节点的id
     * @param child      - 需要更新父指针的子节点的id
     * @throws DbException
     * @throws TransactionAbortedException
     */
    private void updateParentPointer(TransactionId tid, Map<PageId, Page> dirtypages, BTreePageId pid, BTreePageId child) throws DbException, TransactionAbortedException {
        // 获取子节点页面
        BTreePage p = (BTreePage) getPage(tid, dirtypages, child, Permissions.READ_ONLY);
        // 更新子结点页面的父指针
        if (!p.getParentId().equals(pid)) {
            p = (BTreePage) getPage(tid, dirtypages, child, Permissions.READ_WRITE);
            p.setParentId(pid);
        }
    }

    /**
     * 更新给定页面的每个子节点的父指针，使其正确指向父节点
     *
     * @param tid        - 事务id
     * @param dirtypages - 应该用所有新的脏页更新的脏页列表
     * @param page       - 父页面
     * @throws DbException
     * @throws TransactionAbortedException
     * @see #updateParentPointer(TransactionId, Map, BTreePageId, BTreePageId)
     */
    private void updateParentPointers(TransactionId tid, Map<PageId, Page> dirtypages, BTreeInternalPage page) throws DbException, TransactionAbortedException {
        // TODO:使用这个方法的场景是分裂内部页面，转移页面内容时需要调用该方法，更新对应子结点页面的父指针
        // 获取内部页面的迭代器
        Iterator<BTreeEntry> it = page.iterator();
        BTreePageId pid = page.getId();
        BTreeEntry e = null;
        while (it.hasNext()) {
            e = it.next();
            // TODO:这里更新的是对应条目entry的左侧子结点页面
            updateParentPointer(tid, dirtypages, pid, e.getLeftChild());
        }
        // TODO:这里更新的是最后一个条目entry的右侧子结点页面
        if (e != null) {
            updateParentPointer(tid, dirtypages, pid, e.getRightChild());
        }
    }

    /**
     * 封装锁定/获取页面的过程的方法。
     * 首先该方法检查本地缓存（"dirtypages"），如果在那里找不到请求的页面，就从缓冲池中获取它。
     * 如果页面是以读写权限获取的，它还会将页面添加到 dirtypages 缓存中，因为这些页面可能很快就会被这个事务修改。
     * <p>
     * 需要这个方法来确保在多次访问相同页面时不会丢失页面更新。
     *
     * @param tid        - 事务id
     * @param dirtypages - 应该用所有新的脏页更新的脏页列表
     * @param pid        - 请求的页面的id
     * @param perm       - 对页面请求的权限
     * @return 请求的页面
     * @throws DbException
     * @throws IOException
     * @throws TransactionAbortedException
     */
    Page getPage(TransactionId tid, Map<PageId, Page> dirtypages, BTreePageId pid, Permissions perm) throws DbException, TransactionAbortedException {
        if (dirtypages.containsKey(pid)) {
            return dirtypages.get(pid);
        } else {
            Page p = Database.getBufferPool().getPage(tid, pid, perm);
            if (perm == Permissions.READ_WRITE) {
                dirtypages.put(pid, p);
                // TODO:这里需要对页面进行标记位脏，不然页面置换算法会将这些变脏的页面之间置换，且不会刷新到磁盘中
                p.markDirty(true, tid);
            }
            return p;
        }
    }

    /**
     * 将元组插入到这个BTreeFile中，保持元组的有序性。
     * 如果元组t所属的页面已满，可能会导致页面分裂。
     *
     * @param tid - 事务id
     * @param t   - 要插入的元组
     * @return 被此操作弄脏的所有页面的列表。可能包含多个页面，因为当内部节点分裂时需要更新父指针。
     * @see #splitLeafPage(TransactionId, Map, BTreeLeafPage, Field)
     */
    public List<Page> insertTuple(TransactionId tid, Tuple t) throws DbException, IOException, TransactionAbortedException {
        Map<PageId, Page> dirtypages = new HashMap<>();
        // 获取根指针页面的读锁并使用它来定位根页面
        BTreeRootPtrPage rootPtr = getRootPtrPage(tid, dirtypages);
        BTreePageId rootId = rootPtr.getRootId();

        // 根节点刚刚被创建，所以设置根指针指向它
        if (rootId == null) {
            rootId = new BTreePageId(tableid, numPages(), BTreePageId.LEAF);
            rootPtr = (BTreeRootPtrPage) getPage(tid, dirtypages, BTreeRootPtrPage.getId(tableid), Permissions.READ_WRITE);
            rootPtr.setRootId(rootId);
        }

        // 找到并锁定与键字段对应的最左叶子页面，如果没有更多可用的槽位，则分裂叶子页面
        BTreeLeafPage leafPage = findLeafPage(tid, dirtypages, rootId, Permissions.READ_WRITE, t.getField(keyField), null, BtreeFileOp.INSERT);
        if (leafPage.getNumEmptySlots() == 0) {
            leafPage = splitLeafPage(tid, dirtypages, leafPage, t.getField(keyField));
        }

        // 将元组插入到叶子页面中
        leafPage.insertTuple(t);

        return new ArrayList<>(dirtypages.values());
    }

    /**
     * 处理当B+树页面由于删除操作而变得少于半满的情况。
     * 如果它的兄弟节点有额外的元组/条目，则重新分配这些元组/条目。
     * 否则与其中一个兄弟节点合并。根据需要更新指针。
     *
     * @param tid        - 事务id
     * @param dirtypages - 应该用所有新的脏页更新的脏页列表
     * @param page       - 少于半满的页面
     * @throws DbException
     * @throws IOException
     * @throws TransactionAbortedException
     * @see #handleMinOccupancyLeafPage(TransactionId, Map, BTreeLeafPage, BTreeInternalPage, BTreeEntry, BTreeEntry)
     * @see #handleMinOccupancyInternalPage(TransactionId, Map, BTreeInternalPage, BTreeInternalPage, BTreeEntry, BTreeEntry)
     */
    private void handleMinOccupancyPage(TransactionId tid, Map<PageId, Page> dirtypages, BTreePage page) throws DbException, IOException, TransactionAbortedException {
        BTreePageId parentId = page.getParentId();
        BTreeEntry leftEntry = null;
        BTreeEntry rightEntry = null;
        BTreeInternalPage parent = null;

        // 通过父节点找到左右兄弟节点，确保它们与当前页面有相同的父节点。在父节点中找到对应于当前页面和兄弟节点的条目
        if (parentId.pgcateg() != BTreePageId.ROOT_PTR) {
            parent = (BTreeInternalPage) getPage(tid, dirtypages, parentId, Permissions.READ_WRITE);
            Iterator<BTreeEntry> ite = parent.iterator();
            while (ite.hasNext()) {
                BTreeEntry e = ite.next();
                if (e.getLeftChild().equals(page.getId())) {
                    rightEntry = e;
                    break;
                } else if (e.getRightChild().equals(page.getId())) {
                    leftEntry = e;
                }
            }
        }

        if (page.getId().pgcateg() == BTreePageId.LEAF) {
            handleMinOccupancyLeafPage(tid, dirtypages, (BTreeLeafPage) page, parent, leftEntry, rightEntry);
        } else {
            // 处理内部结点页面
            handleMinOccupancyInternalPage(tid, dirtypages, (BTreeInternalPage) page, parent, leftEntry, rightEntry);
        }
    }

    /**
     * 处理当叶子页面由于删除操作而变得少于半满的情况。
     * 如果它的兄弟节点有额外的元组，则重新分配这些元组。
     * 否则与其中一个兄弟节点合并。根据需要更新指针。
     *
     * @param tid        - 事务id
     * @param dirtypages - 应该用所有新的脏页更新的脏页列表
     * @param page       - 少于半满的叶子页面
     * @param parent     - 叶子页面的父节点
     * @param leftEntry  - 父节点中指向给定页面及其左兄弟的条目
     * @param rightEntry - 父节点中指向给定页面及其右兄弟的条目
     * @throws DbException
     * @throws IOException
     * @throws TransactionAbortedException
     * @see #mergeLeafPages(TransactionId, Map, BTreeLeafPage, BTreeLeafPage, BTreeInternalPage, BTreeEntry)
     * @see #stealFromLeafPage(BTreeLeafPage, BTreeLeafPage, BTreeInternalPage, BTreeEntry, boolean)
     */
    private void handleMinOccupancyLeafPage(TransactionId tid, Map<PageId, Page> dirtypages, BTreeLeafPage page, BTreeInternalPage parent, BTreeEntry leftEntry, BTreeEntry rightEntry) throws DbException, IOException, TransactionAbortedException {
        BTreePageId leftSiblingId = null;
        BTreePageId rightSiblingId = null;
        if (leftEntry != null) leftSiblingId = leftEntry.getLeftChild();
        if (rightEntry != null) rightSiblingId = rightEntry.getRightChild();

        int maxEmptySlots = page.getMaxTuples() - page.getMaxTuples() / 2; // ceiling
        if (leftSiblingId != null) {
            BTreeLeafPage leftSibling = (BTreeLeafPage) getPage(tid, dirtypages, leftSiblingId, Permissions.READ_WRITE);
            // 如果左兄弟节点处于最小占用率，则与它合并。否则从它那里窃取一些元组
            if (leftSibling.getNumEmptySlots() >= maxEmptySlots) {
                mergeLeafPages(tid, dirtypages, leftSibling, page, parent, leftEntry);
            } else {
                stealFromLeafPage(page, leftSibling, parent, leftEntry, false);
            }
        } else if (rightSiblingId != null) {
            BTreeLeafPage rightSibling = (BTreeLeafPage) getPage(tid, dirtypages, rightSiblingId, Permissions.READ_WRITE);
            // 如果右兄弟节点处于最小占用率，则与它合并。否则从它那里窃取一些元组
            if (rightSibling.getNumEmptySlots() >= maxEmptySlots) {
                mergeLeafPages(tid, dirtypages, page, rightSibling, parent, rightEntry);
            } else {
                stealFromLeafPage(page, rightSibling, parent, rightEntry, true);
            }
        }
    }

    /**
     * 从兄弟节点偷取元组并复制到给定页面，使两个页面至少都是半满的。
     * 更新父节点的条目，使其键与右侧页面中第一个元组的键字段匹配。
     *
     * @param page           - 少于半满的叶子页面
     * @param sibling        - 有多余元组可以分享的兄弟节点
     * @param parent         - 这两个叶子页面的父节点
     * @param entry          - 父节点中指向这两个叶子页面的条目
     * @param isRightSibling - 兄弟节点是否是右兄弟
     * @throws DbException
     */
    public void stealFromLeafPage(BTreeLeafPage page, BTreeLeafPage sibling, BTreeInternalPage parent, BTreeEntry entry, boolean isRightSibling) throws DbException {
        // 从兄弟节点移动一些元组到当前页面，使得元组均匀分布。确保更新相应的父节点条目。
        // 获取兄弟页面的元组迭代器
        Iterator<Tuple> siblingTuples = isRightSibling ? sibling.iterator() : sibling.reverseIterator();
        // 计算当前页面需要向兄弟页面偷取元组的数量
        int numsSteal = (sibling.getNumTuples() - page.getNumTuples()) / 2;
        // 转移元组
        for (int i = 0; i < numsSteal; ++i) {
            Tuple tuple = siblingTuples.next();
            sibling.deleteTuple(tuple);
            page.insertTuple(tuple);
        }
        // 更新父结点页面的条目，使其键与右侧页面中第一个元组的键字段匹配，或使其键与左侧页面中最后一个元组的键字段匹配
        Tuple seperateTuple = siblingTuples.next();
        entry.setKey(seperateTuple.getField(keyField));
        parent.updateEntry(entry);
    }

    /**
     * 处理当内部页面由于删除操作而变得少于半满的情况。
     * 如果它的兄弟节点有额外的条目，则重新分配这些条目。
     * 否则与其中一个兄弟节点合并。根据需要更新指针。
     *
     * @param tid        - 事务id
     * @param dirtypages - 应该用所有新的脏页更新的脏页列表
     * @param page       - 少于半满的内部页面
     * @param parent     - 内部页面的父节点
     * @param leftEntry  - 父节点中指向给定页面及其左兄弟的条目
     * @param rightEntry - 父节点中指向给定页面及其右兄弟的条目
     * @throws DbException
     * @throws IOException
     * @throws TransactionAbortedException
     * @see #mergeInternalPages(TransactionId, Map, BTreeInternalPage, BTreeInternalPage, BTreeInternalPage, BTreeEntry)
     * @see #stealFromLeftInternalPage(TransactionId, Map, BTreeInternalPage, BTreeInternalPage, BTreeInternalPage, BTreeEntry)
     * @see #stealFromRightInternalPage(TransactionId, Map, BTreeInternalPage, BTreeInternalPage, BTreeInternalPage, BTreeEntry)
     */
    private void handleMinOccupancyInternalPage(TransactionId tid, Map<PageId, Page> dirtypages, BTreeInternalPage page, BTreeInternalPage parent, BTreeEntry leftEntry, BTreeEntry rightEntry) throws DbException, IOException, TransactionAbortedException {
        BTreePageId leftSiblingId = null;
        BTreePageId rightSiblingId = null;
        if (leftEntry != null) leftSiblingId = leftEntry.getLeftChild();
        if (rightEntry != null) rightSiblingId = rightEntry.getRightChild();

        int maxEmptySlots = page.getMaxEntries() - page.getMaxEntries() / 2; // ceiling
        if (leftSiblingId != null) {
            BTreeInternalPage leftSibling = (BTreeInternalPage) getPage(tid, dirtypages, leftSiblingId, Permissions.READ_WRITE);
            // 如果左兄弟节点处于最小占用率，则与它合并。否则从它那里窃取一些条目
            if (leftSibling.getNumEmptySlots() >= maxEmptySlots) {
                mergeInternalPages(tid, dirtypages, leftSibling, page, parent, leftEntry);
            } else {
                stealFromLeftInternalPage(tid, dirtypages, page, leftSibling, parent, leftEntry);
            }
        } else if (rightSiblingId != null) {
            BTreeInternalPage rightSibling = (BTreeInternalPage) getPage(tid, dirtypages, rightSiblingId, Permissions.READ_WRITE);
            // 如果右兄弟节点处于最小占用率，则与它合并。否则从它那里窃取一些条目
            if (rightSibling.getNumEmptySlots() >= maxEmptySlots) {
                mergeInternalPages(tid, dirtypages, page, rightSibling, parent, rightEntry);
            } else {
                stealFromRightInternalPage(tid, dirtypages, page, rightSibling, parent, rightEntry);
            }
        }
    }

    /**
     * 从左兄弟节点偷取条目并复制到给定页面，使两个页面至少都是半满的。
     * TODO:可以将键视为通过父节点条目进行旋转，因此父节点中的原始键被"下拉"到右侧页面，而左侧页面中的最后一个键被"上推"到父节点。根据需要更新父指针。
     *
     * @param tid         - 事务id
     * @param dirtypages  - 应该用所有新的脏页更新的脏页列表
     * @param page        - 少于半满的内部页面
     * @param leftSibling - 有多余条目可以分享的左兄弟节点
     * @param parent      - 这两个内部页面的父节点
     * @param parentEntry - 父节点中指向这两个内部页面的条目
     * @throws DbException
     * @throws TransactionAbortedException
     * @see #updateParentPointers(TransactionId, Map, BTreeInternalPage)
     */
    public void stealFromLeftInternalPage(TransactionId tid, Map<PageId, Page> dirtypages, BTreeInternalPage page, BTreeInternalPage leftSibling, BTreeInternalPage parent, BTreeEntry parentEntry) throws DbException, TransactionAbortedException {
        // 从左兄弟节点移动一些条目到当前页面，使得条目均匀分布。确保更新相应的父节点条目。确保更新所有被移动条目中的子节点的父指针。
        // 计算当前页面需要向左兄弟页面偷取条目的数量
        int numsSteal = (leftSibling.getNumEntries() - page.getNumEntries()) / 2;
        // 获取左兄弟页面的最后一个条目
        BTreeEntry leftPageLastEntry = leftSibling.reverseIterator().next();
        // 与B树的操作类似，需要先将父结点对应的分割条目拉下来插入到当前页面中，然后转移左兄弟页面的条目，最后更新父结点页面的条目
        BTreeEntry oldSeperateEntryInParent = new BTreeEntry(parentEntry.getKey(), leftPageLastEntry.getRightChild(), page.iterator().next().getLeftChild());
        page.insertEntry(oldSeperateEntryInParent);
        // 获取左兄弟页面的反向条目迭代器
        Iterator<BTreeEntry> entrys = leftSibling.reverseIterator();
        // 将sibling的entry取出，插入page，因为当前页面已经在此之前插入了一个条目，这里就只需插入numsSteal-1个条目
        for (int i = 0; i < numsSteal - 1; ++i) {
            BTreeEntry entry = entrys.next();
            leftSibling.deleteKeyAndRightChild(entry);
            page.insertEntry(entry);
        }
        // 更新父结点页面的条目，TODO:根据方法描述，需要使其键与左侧页面中的最后一个键字段匹配
        BTreeEntry entry = entrys.next();
        leftSibling.deleteKeyAndRightChild(entry);
        parentEntry.setKey(entry.getKey());
        parent.updateEntry(parentEntry);
        // 更新父结点页面的子结点页面的父指针
        updateParentPointers(tid, dirtypages, page);
        /**
         * 更新脏页，TODO:由于{@link #getPage(TransactionId, Map, BTreePageId, Permissions)方法如果是读写权限，会自动更新脏页，所以这里不需要再更新}
         */
//        dirtypages.put(page.getId(), page);
//        dirtypages.put(leftSibling.getId(), leftSibling);
//        dirtypages.put(parent.getId(), parent);
    }

    /**
     * 从右兄弟节点偷取条目并复制到给定页面，使两个页面至少都是半满的。
     * TODO:可以将键视为通过父节点条目进行旋转，因此父节点中的原始键被"下拉"到左侧页面，而右侧页面中的第一个键被"上推"到父节点。根据需要更新父指针。
     *
     * @param tid          - 事务id
     * @param dirtypages   - 应该用所有新的脏页更新的脏页列表
     * @param page         - 少于半满的内部页面
     * @param rightSibling - 有多余条目可以分享的右兄弟节点
     * @param parent       - 这两个内部页面的父节点
     * @param parentEntry  - 父节点中指向这两个内部页面的条目
     * @throws DbException
     * @throws TransactionAbortedException
     * @see #updateParentPointers(TransactionId, Map, BTreeInternalPage)
     */
    public void stealFromRightInternalPage(TransactionId tid, Map<PageId, Page> dirtypages, BTreeInternalPage page, BTreeInternalPage rightSibling, BTreeInternalPage parent, BTreeEntry parentEntry) throws DbException, TransactionAbortedException {
        // 从右兄弟节点移动一些条目到当前页面，使得条目均匀分布。确保更新相应的父节点条目。确保更新所有被移动条目中的子节点的父指针。
        // 计算当前页面需要向右兄弟页面偷取条目的数量
        int numsSteal = (rightSibling.getNumEntries() - page.getNumEntries()) / 2;
        // 获取右兄弟页面的第一个条目
        BTreeEntry rightPageFirstEntry = rightSibling.iterator().next();
        // 与B树的操作类似，需要先将父结点对应的分割条目拉下来插入到当前页面中，然后转移右兄弟页面的条目，最后更新父结点页面的条目
        BTreeEntry oldSeperateEntryInParent = new BTreeEntry(parentEntry.getKey(), page.reverseIterator().next().getRightChild(), rightPageFirstEntry.getLeftChild());
        page.insertEntry(oldSeperateEntryInParent);
        // 获取右兄弟页面的条目迭代器
        Iterator<BTreeEntry> entrys = rightSibling.iterator();
        // 将sibling的entry取出，插入page，因为当前页面已经在此之前插入了一个条目，这里就只需插入numsSteal-1个条目
        for (int i = 0; i < numsSteal - 1; ++i) {
            BTreeEntry entry = entrys.next();
            rightSibling.deleteKeyAndRightChild(entry);
            page.insertEntry(entry);
        }
        // 更新父结点页面的条目，TODO:根据方法描述，需要使其键与右侧页面中第一个条目的键字段匹配
        BTreeEntry entry = entrys.next();
        rightSibling.deleteKeyAndLeftChild(entry);
        parentEntry.setKey(entry.getKey());
        parent.updateEntry(parentEntry);
        // 更新父结点页面的子结点页面的父指针
        updateParentPointers(tid, dirtypages, page);
        /**
         * 更新脏页，TODO:由于{@link #getPage(TransactionId, Map, BTreePageId, Permissions)方法如果是读写权限，会自动更新脏页，所以这里不需要再更新}
         */
//        dirtypages.put(page.getId(), page);
//        dirtypages.put(rightSibling.getId(), rightSibling);
//        dirtypages.put(parent.getId(), parent);
    }

    /**
     * 通过将右页面的所有元组移动到左页面来合并两个叶子页面。
     * 从父节点中删除相应的键和右子指针，并递归处理父节点低于最小占用率的情况。
     * 根据需要更新兄弟指针，并使右页面可重用。
     *
     * @param tid         - 事务id
     * @param dirtypages  - 应该用所有新的脏页更新的脏页列表
     * @param leftPage    - 左叶子页面
     * @param rightPage   - 右叶子页面
     * @param parent      - 两个页面的父节点
     * @param parentEntry - 父节点中对应于leftPage和rightPage的条目
     * @throws DbException
     * @throws IOException
     * @throws TransactionAbortedException
     * @see #deleteParentEntry(TransactionId, Map, BTreePage, BTreeInternalPage, BTreeEntry)
     */
    public void mergeLeafPages(TransactionId tid, Map<PageId, Page> dirtypages, BTreeLeafPage leftPage, BTreeLeafPage rightPage, BTreeInternalPage parent, BTreeEntry parentEntry) throws DbException, IOException, TransactionAbortedException {
        // 将右页面的所有元组移动到左页面，更新兄弟指针，并使右页面可重用。删除父节点中对应于合并的两个页面的条目 -deleteParentEntry()在这里会很有用
        // 获取右兄弟页面的元组迭代器
        Iterator<Tuple> tuples = rightPage.iterator();
        // 转移元组
        while (tuples.hasNext()) {
            Tuple tuple = tuples.next();
            rightPage.deleteTuple(tuple);
            leftPage.insertTuple(tuple);
        }
        // 维持底层叶子结点页面的双链表结构
        if (rightPage.getRightSiblingId() != null) {
            BTreeLeafPage rightSibling = (BTreeLeafPage) getPage(tid, dirtypages, rightPage.getRightSiblingId(), Permissions.READ_WRITE);
            rightSibling.setLeftSiblingId(leftPage.getId());
            /**
             * 更新脏页，TODO:由于{@link #getPage(TransactionId, Map, BTreePageId, Permissions)方法如果是读写权限，会自动更新脏页，所以这里不需要再更新}
             */
//            dirtypages.put(rightPage.getRightSiblingId(), rightSibling);
        }
        leftPage.setRightSiblingId(rightPage.getRightSiblingId());
        // 释放右页面，设置为空页面，方便后续重用
        setEmptyPage(tid, dirtypages, rightPage.getId().getPageNumber());
        // 删除父节点中对应条目
        deleteParentEntry(tid, dirtypages, leftPage, parent, parentEntry);
        /**
         * 更新脏页，TODO:由于{@link #getPage(TransactionId, Map, BTreePageId, Permissions)方法如果是读写权限，会自动更新脏页，所以这里不需要再更新}
         */
//        dirtypages.put(leftPage.getId(), leftPage);
//        dirtypages.put(rightPage.getId(), rightPage);
//        dirtypages.put(parent.getId(), parent);
    }

    /**
     * 通过将右页面的所有条目移动到左页面并从父条目中"下拉"相应的键来合并两个内部页面。
     * 从父节点中删除相应的键和右子指针，并递归处理父节点低于最小占用率的情况。
     * 根据需要更新父指针，并使右页面可重用。
     *
     * @param tid         - 事务id
     * @param dirtypages  - 应该用所有新的脏页更新的脏页列表
     * @param leftPage    - 左内部页面
     * @param rightPage   - 右内部页面
     * @param parent      - 两个页面的父节点
     * @param parentEntry - 父节点中对应于leftPage和rightPage的条目
     * @throws DbException
     * @throws IOException
     * @throws TransactionAbortedException
     * @see #deleteParentEntry(TransactionId, Map, BTreePage, BTreeInternalPage, BTreeEntry)
     * @see #updateParentPointers(TransactionId, Map, BTreeInternalPage)
     */
    public void mergeInternalPages(TransactionId tid, Map<PageId, Page> dirtypages, BTreeInternalPage leftPage, BTreeInternalPage rightPage, BTreeInternalPage parent, BTreeEntry parentEntry) throws DbException, IOException, TransactionAbortedException {
        // 将右页面的所有条目移动到左页面，更新被移动条目中子节点的父指针，并使右页面可重用，删除父节点中对应于合并的两个页面的条目，deleteParentEntry()在这里会很有用
        // 获取右页面的条目迭代器
        Iterator<BTreeEntry> entrys = rightPage.iterator();
        // TODO:与合并叶子节点的区别是需要将父节点对应条目拉下来一起合并
        BTreeEntry midEntry = new BTreeEntry(parentEntry.getKey(), leftPage.reverseIterator().next().getRightChild(), rightPage.iterator().next().getLeftChild());
        // 插入父节点对应条目
        leftPage.insertEntry(midEntry);
        // 删除父节点中对应条目
        deleteParentEntry(tid, dirtypages, leftPage, parent, parentEntry);
        // 转移右兄弟页面的条目
        while (entrys.hasNext()) {
            BTreeEntry entry = entrys.next();
            rightPage.deleteKeyAndLeftChild(entry);
            leftPage.insertEntry(entry);
        }
        // 释放右页面，设置为空页面，方便后续重用
        setEmptyPage(tid, dirtypages, rightPage.getId().getPageNumber());
        // 更新插入子页的对应父页
        updateParentPointers(tid, dirtypages, leftPage);
        /**
         * 更新脏页，TODO:由于{@link #getPage(TransactionId, Map, BTreePageId, Permissions)方法如果是读写权限，会自动更新脏页，所以这里不需要再更新}
         */
//         dirtypages.put(leftPage.getId(), leftPage);
//         dirtypages.put(rightPage.getId(), rightPage);
//         dirtypages.put(parent.getId(), parent);
    }

    /**
     * 封装从父节点删除条目（特别是键和右子节点）的过程的方法。
     * 如果父节点变为空（没有剩余的键），这表明它是根节点，应该被其唯一剩余的子节点替换。
     * 否则，如果非根内部节点的占用率低于最小值，它应该从其兄弟节点中窃取条目或与兄弟节点合并。
     *
     * @param tid         - 事务id
     * @param dirtypages  - 应该用所有新的脏页更新的脏页列表
     * @param leftPage    - 删除键和右子节点后剩余的子节点
     * @param parent      - 包含要删除条目的父节点
     * @param parentEntry - 要删除的条目
     * @throws DbException
     * @throws IOException
     * @throws TransactionAbortedException
     * @see #handleMinOccupancyPage(TransactionId, Map, BTreePage)
     */
    private void deleteParentEntry(TransactionId tid, Map<PageId, Page> dirtypages, BTreePage leftPage, BTreeInternalPage parent, BTreeEntry parentEntry) throws DbException, IOException, TransactionAbortedException {
        // 删除父节点中的条目。如果父节点低于最小占用率，从其兄弟节点获取一些条目或与其中一个兄弟节点合并
        parent.deleteKeyAndRightChild(parentEntry);
        int maxEmptySlots = parent.getMaxEntries() - parent.getMaxEntries() / 2; // ceiling
        if (parent.getNumEmptySlots() == parent.getMaxEntries()) {
            // 这是父节点中的最后一个条目。在这种情况下，应该删除父节点（根节点），合并后的页面将成为新的根节点
            BTreePageId rootPtrId = parent.getParentId();
            if (rootPtrId.pgcateg() != BTreePageId.ROOT_PTR) {
                throw new DbException("attempting to delete a non-root node");
            }
            BTreeRootPtrPage rootPtr = (BTreeRootPtrPage) getPage(tid, dirtypages, rootPtrId, Permissions.READ_WRITE);
            leftPage.setParentId(rootPtrId);
            rootPtr.setRootId(leftPage.getId());

            // 释放父页面以便重用
            setEmptyPage(tid, dirtypages, parent.getId().getPageNumber());
        } else if (parent.getNumEmptySlots() > maxEmptySlots) {
            handleMinOccupancyPage(tid, dirtypages, parent);
        }
    }

    /**
     * 从此B树文件中删除一个元组。
     * 如果页面变得少于半满，可能会导致页面合并或重新分配条目/元组。
     *
     * @param tid - 事务id
     * @param t   - 要删除的元组
     * @return 被此操作弄脏的所有页面的列表。可能包含许多页面，因为当内部节点合并时需要更新父指针。
     * @see #handleMinOccupancyPage(TransactionId, Map, BTreePage)
     */
    public List<Page> deleteTuple(TransactionId tid, Tuple t) throws DbException, IOException, TransactionAbortedException {
        Map<PageId, Page> dirtypages = new HashMap<>();

        BTreePageId pageId = new BTreePageId(tableid, t.getRecordId().getPageId().getPageNumber(), BTreePageId.LEAF);
        BTreeLeafPage page = (BTreeLeafPage) getPage(tid, dirtypages, pageId, Permissions.READ_WRITE);
        page.deleteTuple(t);

        // 如果页面低于最小占用率，从其兄弟节点获取一些元组或与其中一个兄弟节点合并
        int maxEmptySlots = page.getMaxTuples() - page.getMaxTuples() / 2; // ceiling
        if (page.getNumEmptySlots() > maxEmptySlots) {
            handleMinOccupancyPage(tid, dirtypages, page);
        }

        return new ArrayList<>(dirtypages.values());
    }

    /**
     * 获取根指针页面的读锁。如果需要，创建根指针页面和根页面。
     *
     * @param tid        - 事务id
     * @param dirtypages - 应该用所有新的脏页更新的脏页列表
     * @return 根指针页面
     * @throws DbException
     * @throws IOException
     * @throws TransactionAbortedException
     */
    BTreeRootPtrPage getRootPtrPage(TransactionId tid, Map<PageId, Page> dirtypages) throws DbException, IOException, TransactionAbortedException {
        synchronized (this) {
            if (f.length() == 0) {
                // 创建根指针页面和根页面
                BufferedOutputStream bw = new BufferedOutputStream(
                        new FileOutputStream(f, true));
                byte[] emptyRootPtrData = BTreeRootPtrPage.createEmptyPageData();
                byte[] emptyLeafData = BTreeLeafPage.createEmptyPageData();
                bw.write(emptyRootPtrData);
                bw.write(emptyLeafData);
                bw.close();
            }
        }

        // 获取根指针页面的读锁
        return (BTreeRootPtrPage) getPage(tid, dirtypages, BTreeRootPtrPage.getId(tableid), Permissions.READ_ONLY);
    }

    /**
     * 获取此B树文件中第一个空页面的页面编号。
     * 如果现有页面都不为空，则创建一个新页面。
     *
     * @param tid        - 事务id
     * @param dirtypages - 应该用所有新的脏页更新的脏页列表
     * @return 第一个空页面的页面编号
     * @throws DbException
     * @throws IOException
     * @throws TransactionAbortedException
     */
    public int getEmptyPageNo(TransactionId tid, Map<PageId, Page> dirtypages) throws DbException, IOException, TransactionAbortedException {
        // 获取根指针页面的读锁并用它来定位第一个头页面
        BTreeRootPtrPage rootPtr = getRootPtrPage(tid, dirtypages);
        BTreePageId headerId = rootPtr.getHeaderId();
        int emptyPageNo = 0;

        if (headerId != null) {
            BTreeHeaderPage headerPage = (BTreeHeaderPage) getPage(tid, dirtypages, headerId, Permissions.READ_ONLY);
            int headerPageCount = 0;
            // 尝试找到一个有空槽的头页面
            while (headerPage != null && headerPage.getEmptySlot() == -1) {
                headerId = headerPage.getNextPageId();
                if (headerId != null) {
                    headerPage = (BTreeHeaderPage) getPage(tid, dirtypages, headerId, Permissions.READ_ONLY);
                    headerPageCount++;
                } else {
                    headerPage = null;
                }
            }

            // 如果headerPage不为空，它必定有一个空槽
            if (headerPage != null) {
                headerPage = (BTreeHeaderPage) getPage(tid, dirtypages, headerId, Permissions.READ_WRITE);
                int emptySlot = headerPage.getEmptySlot();
                headerPage.markSlotUsed(emptySlot, true);
                // TODO:计算新的空页面编号，既不是BTreeHeaderPage类型，也不是BTreeRootPtrPage类型，是BTreeInternalPage或BTreeLeafPage类型的
                emptyPageNo = headerPageCount * BTreeHeaderPage.getNumSlots() + emptySlot;
            }
        }

        // 处理到这里时，可能是headerPage为空，没有头页面。或者headerPage不为空，但是没有空闲槽位
        if (headerId == null) {
            synchronized (this) {
                // 创建新页面
                BufferedOutputStream bw = new BufferedOutputStream(new FileOutputStream(f, true));
                byte[] emptyData = BTreeInternalPage.createEmptyPageData();
                bw.write(emptyData);
                bw.close();
                emptyPageNo = numPages();
            }
        }

        return emptyPageNo;
    }

    /**
     * 封装创建新页面的过程的方法。
     * 如果可能，它会重用旧页面，如果没有可用的页面则创建一个新页面。
     * 它会擦除磁盘和缓存中的页面，并返回一个带有读写权限锁定的干净副本。
     *
     * @param tid        - 事务id
     * @param dirtypages - 应该用所有新的脏页更新的脏页列表
     * @param pgcateg    - 新页面的BTreePageId类别。可以是LEAF、INTERNAL或HEADER
     * @return 新的空页面
     * @throws DbException
     * @throws IOException
     * @throws TransactionAbortedException
     * @see #getEmptyPageNo(TransactionId, Map)
     * @see #setEmptyPage(TransactionId, Map, int)
     */
    private Page getEmptyPage(TransactionId tid, Map<PageId, Page> dirtypages, int pgcateg) throws DbException, IOException, TransactionAbortedException {
        // 创建新页面
        int emptyPageNo = getEmptyPageNo(tid, dirtypages);
        BTreePageId newPageId = new BTreePageId(tableid, emptyPageNo, pgcateg);

        // 将空页面写入磁盘
        RandomAccessFile rf = new RandomAccessFile(f, "rw");
        rf.seek(BTreeRootPtrPage.getPageSize() + (long) (emptyPageNo - 1) * BufferPool.getPageSize());
        rf.write(BTreePage.createEmptyPageData());
        rf.close();

        // 确保该页面不在缓冲池或本地缓存中
        Database.getBufferPool().discardPage(newPageId);
        dirtypages.remove(newPageId);

        // 从缓冲池中获取新页面
        return getPage(tid, dirtypages, newPageId, Permissions.READ_WRITE);
    }

    /**
     * 在此B树文件中将一个页面标记为空。找到对应的头页面（如果需要则创建），并在头页面中将对应的槽位标记为空。
     *
     * @param tid         - 事务id
     * @param dirtypages  - 应该用所有新的脏页更新的脏页列表
     * @param emptyPageNo - 空页面的页面编号
     * @throws DbException
     * @throws IOException
     * @throws TransactionAbortedException
     * @see #getEmptyPage(TransactionId, Map, int)
     */
    public void setEmptyPage(TransactionId tid, Map<PageId, Page> dirtypages, int emptyPageNo) throws DbException, IOException, TransactionAbortedException {
        // 如果这是文件中的最后一页（且不是唯一一页），只需截断文件
        // @TODO: 注释掉，因为我们可能应该在事务中止的情况下在其他地方执行此操作....
//		synchronized(this) {
//			if(emptyPageNo == numPages()) {
//				if(emptyPageNo <= 1) {
//					// 如果这是文件中唯一的一页，只需返回。这只意味着我们有一个空的根页面
//					return;
//				}
//				long newSize = f.length() - BufferPool.getPageSize();
//				FileOutputStream fos = new FileOutputStream(f, true);
//				FileChannel fc = fos.getChannel();
//				fc.truncate(newSize);
//				fc.close();
//				fos.close();
//				return;
//			}
//		}

        // 否则，获取根指针页面的读锁并用它来定位第一个头页面
        BTreeRootPtrPage rootPtr = getRootPtrPage(tid, dirtypages);
        BTreePageId headerId = rootPtr.getHeaderId();
        BTreePageId prevId = null;
        int headerPageCount = 0;

        // 如果没有头页面，创建第一个头页面并更新BTreeRootPtrPage中的头指针
        if (headerId == null) {
            rootPtr = (BTreeRootPtrPage) getPage(tid, dirtypages, BTreeRootPtrPage.getId(tableid), Permissions.READ_WRITE);

            BTreeHeaderPage headerPage = (BTreeHeaderPage) getEmptyPage(tid, dirtypages, BTreePageId.HEADER);
            headerId = headerPage.getId();
            headerPage.init();
            rootPtr.setHeaderId(headerId);
        }

        // 遍历所有现有的头页面，找到包含与emptyPageNo对应的槽的那个
        while (headerId != null && (headerPageCount + 1) * BTreeHeaderPage.getNumSlots() < emptyPageNo) {
            BTreeHeaderPage headerPage = (BTreeHeaderPage) getPage(tid, dirtypages, headerId, Permissions.READ_ONLY);
            prevId = headerId;
            headerId = headerPage.getNextPageId();
            headerPageCount++;
        }

        // 此时headerId应该为null或设置为包含与emptyPageNo对应槽的headerPage
        // 添加头页面，直到我们有一个包含与emptyPageNo对应槽的页面
        while ((headerPageCount + 1) * BTreeHeaderPage.getNumSlots() < emptyPageNo) {
            BTreeHeaderPage prevPage = (BTreeHeaderPage) getPage(tid, dirtypages, prevId, Permissions.READ_WRITE);

            BTreeHeaderPage headerPage = (BTreeHeaderPage) getEmptyPage(tid, dirtypages, BTreePageId.HEADER);
            headerId = headerPage.getId();
            headerPage.init();
            headerPage.setPrevPageId(prevId);
            prevPage.setNextPageId(headerId);

            headerPageCount++;
            prevId = headerId;
        }

        // 现在headerId应该设置为包含与emptyPageNo对应槽的headerPage
        BTreeHeaderPage headerPage = (BTreeHeaderPage) getPage(tid, dirtypages, headerId, Permissions.READ_WRITE);
        int emptySlot = emptyPageNo - headerPageCount * BTreeHeaderPage.getNumSlots();
        headerPage.markSlotUsed(emptySlot, false);
    }

    /**
     * 根据其IndexPredicate值从文件中获取指定的元组，代表指定的事务执行。
     * 此方法将获取文件受影响页面的读锁，并可能会阻塞直到获得锁。
     *
     * @param tid   - 事务id
     * @param ipred - 用于过滤的索引谓词值
     * @return 过滤后的元组的迭代器
     */
    public DbFileIterator indexIterator(TransactionId tid, IndexPredicate ipred) {
        return new BTreeSearchIterator(this, tid, ipred);
    }

    /**
     * 获取此B+树文件中所有元组的迭代器，按排序顺序。
     * 此方法将获取文件受影响页面的读锁，并可能会阻塞直到获得锁。
     *
     * @param tid - 事务id
     * @return 此文件中所有元组的迭代器
     */
    public DbFileIterator iterator(TransactionId tid) {
        return new BTreeFileIterator(this, tid);
    }

}

/**
 * 辅助类，用于实现B树文件上的元组的Java迭代器
 */
class BTreeFileIterator extends AbstractDbFileIterator {

    Iterator<Tuple> it = null;
    BTreeLeafPage curp = null;

    final TransactionId tid;
    final BTreeFile f;

    /**
     * 此迭代器的构造函数
     *
     * @param f   - 包含元组的BTreeFile
     * @param tid - 事务id
     */
    public BTreeFileIterator(BTreeFile f, TransactionId tid) {
        this.f = f;
        this.tid = tid;
    }

    /**
     * 通过获取第一个叶子页面的迭代器来打开此迭代器
     */
    public void open() throws DbException, TransactionAbortedException {
        BTreeRootPtrPage rootPtr = (BTreeRootPtrPage) Database.getBufferPool().getPage(tid, BTreeRootPtrPage.getId(f.getId()), Permissions.READ_ONLY);
        BTreePageId root = rootPtr.getRootId();
        curp = f.findLeafPage(tid, root, null, null, BtreeFileOp.SEARCH);
        it = curp.iterator();
    }

    /**
     * 从当前页面读取下一个元组（如果还有更多元组），或者通过跟随右兄弟指针从下一个页面读取。
     *
     * @return 下一个元组，如果不存在则返回null
     */
    @Override
    protected Tuple readNext() throws TransactionAbortedException, DbException {
        if (it != null && !it.hasNext())
            it = null;

        while (it == null && curp != null) {
            BTreePageId nextp = curp.getRightSiblingId();
            if (nextp == null) {
                curp = null;
            } else {
                curp = (BTreeLeafPage) Database.getBufferPool().getPage(tid, nextp, Permissions.READ_ONLY);
                it = curp.iterator();
                if (!it.hasNext())
                    it = null;
            }
        }

        if (it == null)
            return null;
        return it.next();
    }

    /**
     * 将此迭代器重置回元组的开始位置
     */
    public void rewind() throws DbException, TransactionAbortedException {
        close();
        open();
    }

    /**
     * 关闭迭代器
     */
    public void close() {
        super.close();
        it = null;
        curp = null;
    }
}

/**
 * 辅助类，实现用于在B+树文件上搜索元组的DbFileIterator
 */
class BTreeSearchIterator extends AbstractDbFileIterator {

    Iterator<Tuple> it = null;
    BTreeLeafPage curp = null;

    final TransactionId tid;
    final BTreeFile f;
    final IndexPredicate ipred;

    /**
     * 此迭代器的构造函数
     *
     * @param f     - 包含元组的BTreeFile
     * @param tid   - 事务id
     * @param ipred - 用于过滤的谓词
     */
    public BTreeSearchIterator(BTreeFile f, TransactionId tid, IndexPredicate ipred) {
        this.f = f;
        this.tid = tid;
        this.ipred = ipred;
    }

    /**
     * 通过获取适用于给定谓词操作的第一个叶子页面的迭代器来打开此迭代器
     */
    public void open() throws DbException, TransactionAbortedException {
        BTreeRootPtrPage rootPtr = (BTreeRootPtrPage) Database.getBufferPool().getPage(tid, BTreeRootPtrPage.getId(f.getId()), Permissions.READ_ONLY);
        BTreePageId root = rootPtr.getRootId();
        if (ipred.getOp() == Op.EQUALS || ipred.getOp() == Op.GREATER_THAN || ipred.getOp() == Op.GREATER_THAN_OR_EQ) {
            curp = f.findLeafPage(tid, root, ipred.getField(), null, BtreeFileOp.SEARCH);
        } else {
            curp = f.findLeafPage(tid, root, null, null, BtreeFileOp.SEARCH);
        }
        it = curp.iterator();
    }

    /**
     * 从当前页面读取下一个满足谓词的元组（如果还有更多元组），或者通过跟随右兄弟指针从下一个页面读取。
     *
     * @return 下一个满足谓词的元组，如果不存在则返回null
     */
    @Override
    protected Tuple readNext() throws TransactionAbortedException, DbException, NoSuchElementException {
        while (it != null) {

            while (it.hasNext()) {
                Tuple t = it.next();
                if (t.getField(f.keyField()).compare(ipred.getOp(), ipred.getField())) {
                    return t;
                } else if (ipred.getOp() == Op.LESS_THAN || ipred.getOp() == Op.LESS_THAN_OR_EQ) {
                    // 如果谓词不满足且操作是小于，我们已经到达了结束点
                    return null;
                } else if (ipred.getOp() == Op.EQUALS && t.getField(f.keyField()).compare(Op.GREATER_THAN, ipred.getField())) {
                    // 如果元组现在大于传入的字段且操作是等于，我们已经到达了结束点
                    return null;
                }
            }

            BTreePageId nextp = curp.getRightSiblingId();
            // 如果右侧没有更多页面，结束迭代
            if (nextp == null) {
                return null;
            } else {
                curp = (BTreeLeafPage) Database.getBufferPool().getPage(tid, nextp, Permissions.READ_ONLY);
                it = curp.iterator();
            }
        }

        return null;
    }

    /**
     * 将此迭代器重置回元组的开始位置
     */
    public void rewind() throws DbException, TransactionAbortedException {
        close();
        open();
    }

    /**
     * 关闭迭代器
     */
    public void close() {
        super.close();
        it = null;
    }
}
