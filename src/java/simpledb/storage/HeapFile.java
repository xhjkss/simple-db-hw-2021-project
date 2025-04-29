package simpledb.storage;

import simpledb.common.Database;
import simpledb.common.DbException;
import simpledb.common.Debug;
import simpledb.common.Permissions;
import simpledb.transaction.TransactionAbortedException;
import simpledb.transaction.TransactionId;

import java.io.*;
import java.util.*;

/**
 * HeapFile 是 DbFile 的实现，它以无特定顺序存储元组集合。
 * 元组存储在页面上，每个页面都是固定大小的，而文件只是这些页面的集合。
 * HeapFile 与 HeapPage 密切合作，HeapPage 构造函数中描述了 HeapPages 的格式。
 *
 * @see HeapPage#HeapPage
 */
public class HeapFile implements DbFile {
    /**
     * HeapFile 对应的物理文件
     */
    private File file;
    /**
     * HeapFile 对应表的元组描述符
     */
    private TupleDesc tupleDesc;

    /**
     * 构造函数，指定某个文件支持堆文件实现。
     *
     * @param f  存储此堆文件的磁盘上后备存储的文件。
     * @param td 此堆文件对应表的元组描述符
     */
    public HeapFile(File f, TupleDesc td) {
        this.file = f;
        this.tupleDesc = td;
    }

    /**
     * 返回在磁盘上支持此 HeapFile 的 File。
     *
     * @return 在磁盘上支持此 HeapFile 的 File。
     */
    public File getFile() {
        return file;
    }

    /**
     * 返回唯一标识此 HeapFile 的 ID。
     * <p>
     * 实现说明：
     * 您需要在某处生成此 tableid，以确保每个 HeapFile 都有一个“唯一 ID”，并且您始终为特定 HeapFile 返回相同的值。
     * 我们建议对堆文件底层文件的绝对文件名进行哈希处理，即 f.getAbsoluteFile().hashCode()
     *
     * @return 唯一标识此 HeapFile 的 ID。
     */
    public int getId() {
        return getFile().getAbsolutePath().hashCode();
    }

    /**
     * 返回存储在此 DbFile 中的表的 TupleDesc。
     *
     * @return 此 DbFile 中表的 TupleDesc。
     */
    public TupleDesc getTupleDesc() {
        return tupleDesc;
    }

    /**
     * 根据PageId从磁盘读取一个页，注意此方法只应该在BufferPool类被直接调用
     * 在其他需要page的地方需要通过BufferPool访问。这样才能实现缓存功能
     *
     * @param pid 要读取的页面的 ID
     * @return
     */
    public Page readPage(PageId pid) {
        Page page = null;
        byte[] data = new byte[BufferPool.getPageSize()];
        try (RandomAccessFile raf = new RandomAccessFile(getFile(), "r")) {
            // page 在 HeapFile 的偏移量，pid.getPageNumber()应该是从0开始的
            int pos = pid.getPageNumber() * BufferPool.getPageSize();
            raf.seek(pos);
            raf.read(data, 0, data.length);
            page = new HeapPage((HeapPageId) pid, data);
        } catch (IOException e) {
            e.printStackTrace();
        }
        return page;
    }

    /**
     * 将指定的页面推送到磁盘。
     *
     * @param page 要写入的页面。page.getId().pageno() 指定了该页面应被写入文件中的偏移位置。
     * @throws IOException 如果写入失败，则抛出异常
     */
    public void writePage(Page page) throws IOException {
        // 获取页面在文件中的偏移量
        int pos = page.getId().getPageNumber() * BufferPool.getPageSize();
        // 将页面数据写入文件
        try (RandomAccessFile raf = new RandomAccessFile(getFile(), "rw")) {
            raf.seek(pos);
            raf.write(page.getPageData());
        } catch (IOException e) {
            throw new IOException("Failed to write page to file", e);
        }
    }

    /**
     * @return 返回此 HeapFile 中的页数
     */
    public int numPages() {
        // 因为该文件会被动态扩展，所以页数可能会发生变化，这里需要动态计算
        return (int) (file.length() / BufferPool.getPageSize());
    }

    /**
     * 代表对应事务 transaction 将指定的 Tuple 插入到文件中。
     * 此方法将在文件受影响的页面上获取锁，并且可能会阻止，直到可以获取锁。
     *
     * @param tid 执行操作的事务id
     * @param t   要添加的元组。应该更新此 Tuples 以反映它现在存储在此文件中。
     * @return 已修改的页面集合对应的 List
     * @throws DbException                 如果无法添加 Tuples，则抛出异常
     * @throws IOException                 如果无法读取 或 写入所需的文件，则抛出异常
     * @throws TransactionAbortedException 如果事务被中止，则抛出异常
     */
    public List<Page> insertTuple(TransactionId tid, Tuple t) throws DbException, IOException, TransactionAbortedException {
        // TODO:需要从BufferPool中读取页面Page，使其加载到内存中
        // 页号返回为[0,numPages)，从中找到一个空闲的页
        int numPages = numPages();
        for (int i = 0; i < numPages; i++) {
            HeapPage page = (HeapPage) Database.getBufferPool().getPage(tid, new HeapPageId(getId(), i), Permissions.READ_WRITE);
            // 如果当前页有空闲槽位，则调用页面插入Tuple的方法，否则继续查找空闲页面
            if (page.getNumEmptySlots() > 0) {
                // 通过HeapPage的insertTuple方法来插入元组
                page.insertTuple(t);
                // 将页面标记为脏页
                page.markDirty(true, tid);
                // 返回已修改的页面集合
                return Collections.singletonList(page);
            }else {
                // TODO:如果当前页没有空闲槽位，则释放该页面，这样看虽然是违反了2PL，但是并没有在该页面上进行读写，只是读了头部数值，则可以对该页面进行释放，实际对数据的读写阶段是没有违反2PL的
                Database.getBufferPool().unsafeReleasePage(tid, page.getId());
            }
        }
        // 如果没有空闲页，则需要创建一个新的页，且需要扩展文件
        // 先创建一个新的页
        HeapPage newPage = new HeapPage(new HeapPageId(getId(), numPages), HeapPage.createEmptyPageData());
        // 将新页写入文件
        writePage(newPage);
        // TODO:从BufferPool获取新页面，不能直接使用创建的新页面，因为操作这个新页面后，缓冲池BufferPool没有这个新页面的相关状态，我们的操作信息就不会被缓冲池所记录
        newPage = (HeapPage) Database.getBufferPool().getPage(tid, newPage.getId(), Permissions.READ_WRITE);
        // 插入元组
        newPage.insertTuple(t);
        // 将页面标记为脏页
        newPage.markDirty(true, tid);
        return Collections.singletonList(newPage);
    }

    /**
     * 代表指定的事务 transaction 从文件中删除指定的元组。
     * 此方法将在文件受影响的页面上获取锁，并且可能会阻止，直到可以获取锁。
     *
     * @param tid 执行操作的事务id
     * @param t   要删除的元组。应该更新此 Tuple 以反映它不再存储在任何页面上。
     * @return 已修改的页面集合对应的 List
     * @throws DbException                 如果 Tuple 无法删除 或 不是文件的成员，则抛出异常
     * @throws IOException                 如果无法读取 或 写入所需的文件，则抛出异常
     * @throws TransactionAbortedException 如果事务被中止，则抛出异常
     */
    public List<Page> deleteTuple(TransactionId tid, Tuple t) throws DbException, TransactionAbortedException {
        // 获取元组所在的页面
        Page page = Database.getBufferPool().getPage(tid, t.getRecordId().getPageId(), Permissions.READ_WRITE);
        // 检查页面是否存在
        if (page == null) {
            throw new DbException("Tuple not found in the file");
        }
        // 从页面中删除元组
        HeapPage heapPage = (HeapPage) page;
        heapPage.deleteTuple(t);
        // 将页面标记为脏页
        heapPage.markDirty(true, tid);
        // 返回已修改的页面集合
        return Collections.singletonList(heapPage);
    }

    /**
     * 返回此 DbFile 中存储的所有元组的迭代器。
     * 迭代器必须使用 BufferPool.getPage，而不是 readPage 遍历页面。
     *
     * @param tid 事务id
     * @return 此 DbFile 中存储的所有 Tuples 的迭代器。
     */
    public DbFileIterator iterator(TransactionId tid) {
        return new HeapFileIterator(tid);
    }

    /**
     * TODO:
     *  返回此 HeapFile 中存储的所有元组的迭代器。
     *  注意不能在 open() 调用时将整个 table 加载到内存中，如果导入非常大的 table，可能导致内存不足问题
     *  注意按照框架规范进行编写代码，即使用AbstractDbFileIterator
     */
    private class HeapFileIterator extends AbstractDbFileIterator {

        private TransactionId tid;

        private int pagePos;

        private Iterator<Tuple> tuplesIteratorInCurrentPage;

        public HeapFileIterator(TransactionId tid) {
            this.tid = tid;
        }

        public Iterator<Tuple> getTuplesInPage(HeapPageId pid) throws TransactionAbortedException, DbException {
            // TODO:不能直接使用HeapFile的readPage方法，而是通过BufferPool来获得page，理由见readPage()方法的Javadoc
            HeapPage page = (HeapPage) Database.getBufferPool().getPage(tid, pid, Permissions.READ_ONLY);
            return page.iterator();
        }

        @Override
        public void open() throws DbException, TransactionAbortedException {
            // 初始化页位置，从0开始
            pagePos = 0;
            HeapPageId pid = new HeapPageId(getId(), pagePos);
            // 加载第一页的tuples
            tuplesIteratorInCurrentPage = getTuplesInPage(pid);
        }

        @Override
        public void rewind() throws DbException, TransactionAbortedException {
            // 直接重新初始化
            open();
        }

        @Override
        public void close() {
            super.close();
            pagePos = 0;
            tuplesIteratorInCurrentPage = null;
        }

        @Override
        protected Tuple readNext() throws DbException, TransactionAbortedException {
            if (tuplesIteratorInCurrentPage == null) {
                // 说明已经被关闭
                return null;
            }
            // 如果当前页还有tuple未遍历
            if (tuplesIteratorInCurrentPage.hasNext()) {
                return tuplesIteratorInCurrentPage.next();
            }
            // 判断是否还有下一页，范围是[0,numPages)，因为当前文件可能有很多页，且可能中间存在空页，我们需要跳过空页
            int numPages = numPages();
            while (pagePos < numPages - 1) {
                // 如果遍历完当前页，测试是否还有页未遍历
                pagePos++;
                HeapPageId pid = new HeapPageId(getId(), pagePos);
                tuplesIteratorInCurrentPage = getTuplesInPage(pid);
                // 如果当前页没有tuple，跳过该空页，继续遍历下一页
                if (!tuplesIteratorInCurrentPage.hasNext()) {
                    continue;
                } else {
                    // 如果当前页有tuple，直接返回
                    return tuplesIteratorInCurrentPage.next();
                }
            }
            // 如果没有更多的页了，返回null
            return null;
        }
    }
}

