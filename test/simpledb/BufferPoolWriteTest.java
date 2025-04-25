package simpledb;

import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import simpledb.common.Database;
import simpledb.common.DbException;
import simpledb.common.Permissions;
import simpledb.common.Utility;
import simpledb.storage.*;
import simpledb.systemtest.SystemTestUtil;

import static org.junit.Assert.*;

import junit.framework.JUnit4TestAdapter;
import simpledb.transaction.TransactionId;

public class BufferPoolWriteTest extends TestUtil.CreateHeapFile {
    private TransactionId tid;

    // 用于在插入操作时返回多个脏页的类
    static class HeapFileDuplicates extends HeapFile {

        private final int duplicates;

        public HeapFileDuplicates(File f, TupleDesc td, int duplicates) {
            super(f, td);
            this.duplicates = duplicates;
        }

        // 此版本的insertTuple会插入相同元组的多个副本，每个副本位于新页面上
        @Override
        public List<Page> insertTuple(TransactionId tid, Tuple t)
                throws DbException, IOException {
            List<Page> dirtypages = new ArrayList<>();
            for (int i = 0; i < duplicates; i++) {
                // create a blank page
                BufferedOutputStream bw = new BufferedOutputStream(new FileOutputStream(super.getFile(), true));
                byte[] emptyData = HeapPage.createEmptyPageData();
                bw.write(emptyData);
                bw.close();
                HeapPage p = new HeapPage(new HeapPageId(super.getId(), super.numPages() - 1),
                        HeapPage.createEmptyPageData());
                p.insertTuple(t);
                dirtypages.add(p);
            }
            return dirtypages;
        }
    }

    /**
     * 为每个单元测试初始化基础资源
     */
    @Before
    public void setUp() throws Exception {
        super.setUp();
        tid = new TransactionId();
    }

    @After
    public void tearDown() {
        Database.getBufferPool().transactionComplete(tid);
    }

    /**
     * {@link BufferPool#insertTuple(TransactionId tid, int tableId, Tuple t)} 的单元测试
     */
    @Test
    public void insertTuple() throws Exception {
        // 我们应该能够在一个空页面上添加 504 个元组
        for (int i = 0; i < 504; ++i) {
            Tuple t = Utility.getHeapTuple(i, 2);
            Database.getBufferPool().insertTuple(tid, empty.getId(), t);
            HeapPage p = (HeapPage) Database.getBufferPool().getPage(tid, t.getRecordId().getPageId(), Permissions.READ_ONLY);
            assertEquals(504 - i - 1, p.getNumEmptySlots());
        }

        // 接下来的 504 个添加应该位于新页面上
        for (int i = 0; i < 504; ++i) {
            Tuple t = Utility.getHeapTuple(i, 2);
            Database.getBufferPool().insertTuple(tid, empty.getId(), t);
            HeapPage p = (HeapPage) Database.getBufferPool().getPage(tid, t.getRecordId().getPageId(), Permissions.READ_ONLY);
            assertEquals(504 - i - 1, p.getNumEmptySlots());
        }
    }

    /**
     * {@link BufferPool#deleteTuple(TransactionId tid, Tuple t)} 的单元测试
     */
    @Test
    public void deleteTuple() throws Exception {
        // 堆文件应有 10 页
        HeapFile hf = SystemTestUtil.createRandomHeapFile(2, 504 * 10, null, null);
        DbFileIterator it = hf.iterator(tid);
        it.open();

        List<Tuple> tuples = new ArrayList<>();
        while (it.hasNext()) {
            tuples.add(it.next());
        }

        // 清除缓存池
        Database.resetBufferPool(BufferPool.DEFAULT_PAGES);

        // 从第一页中删除 504 个元组
        for (int i = 0; i < 504; ++i) {
            Tuple t = tuples.get(i);
            Database.getBufferPool().deleteTuple(tid, t);
            HeapPage p = (HeapPage) Database.getBufferPool().getPage(tid, t.getRecordId().getPageId(), Permissions.READ_ONLY);
            assertEquals(i + 1, p.getNumEmptySlots());
        }

        // 从第二页中删除 504 个元组
        for (int i = 0; i < 504; ++i) {
            Tuple t = tuples.get(i + 504);
            Database.getBufferPool().deleteTuple(tid, t);
            HeapPage p = (HeapPage) Database.getBufferPool().getPage(tid, t.getRecordId().getPageId(), Permissions.READ_ONLY);
            assertEquals(i + 1, p.getNumEmptySlots());
        }
    }

    @Test
    public void handleManyDirtyPages() throws Exception {
        HeapFileDuplicates hfd = new HeapFileDuplicates(empty.getFile(), empty.getTupleDesc(), 10);
        Database.getCatalog().addTable(hfd, SystemTestUtil.getUUID());
        Database.getBufferPool().insertTuple(tid, hfd.getId(), Utility.getHeapTuple(1, 2));

        // 现在，缓冲池中应该有 10 个元组（在 10 个不同的页面上）
        DbFileIterator it = hfd.iterator(tid);
        it.open();

        int count = 0;
        while (it.hasNext()) {
            it.next();
            count++;
        }
        assertEquals(10, count);
    }

    /**
     * JUnit suite target
     */
    public static junit.framework.Test suite() {
        return new JUnit4TestAdapter(BufferPoolWriteTest.class);
    }
}

