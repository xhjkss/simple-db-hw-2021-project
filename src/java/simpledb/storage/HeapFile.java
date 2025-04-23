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
     * HeapFile 中的页数
     */
    private int numPages;

    /**
     * 构造函数，指定某个文件支持堆文件实现。
     *
     * @param f  存储此堆文件的磁盘上后备存储的文件。
     * @param td 此堆文件对应表的元组描述符
     */
    public HeapFile(File f, TupleDesc td) {
        this.file = f;
        this.tupleDesc = td;
        this.numPages = (int) (file.length() / BufferPool.getPageSize());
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

    // see DbFile.java for javadocs
    public void writePage(Page page) throws IOException {
        // some code goes here
        // not necessary for lab1
    }

    /**
     * @return 返回此 HeapFile 中的页数
     */
    public int numPages() {
        return numPages;
    }

    // see DbFile.java for javadocs
    public List<Page> insertTuple(TransactionId tid, Tuple t)
            throws DbException, IOException, TransactionAbortedException {
        // some code goes here
        return null;
        // not necessary for lab1
    }

    // see DbFile.java for javadocs
    public ArrayList<Page> deleteTuple(TransactionId tid, Tuple t) throws DbException,
            TransactionAbortedException {
        // some code goes here
        return null;
        // not necessary for lab1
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
            // 不能直接使用HeapFile的readPage方法，而是通过BufferPool来获得page，理由见readPage()方法的Javadoc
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
            // 判断是否还有下一页，范围是[0,numPages)
            if (pagePos < numPages() - 1) {
                pagePos++;
                HeapPageId pid = new HeapPageId(getId(), pagePos);
                tuplesIteratorInCurrentPage = getTuplesInPage(pid);
                // TODO:这时不能直接return ture，有可能返回的新的迭代器是不含有tuple的
                return tuplesIteratorInCurrentPage.next();
            }
            // 如果没有更多的页了，返回null
            return null;
        }
    }
}

