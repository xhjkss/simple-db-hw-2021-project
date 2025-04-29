package simpledb;

import org.junit.Before;
import org.junit.Test;

import static org.junit.Assert.assertEquals;

import junit.framework.JUnit4TestAdapter;
import simpledb.common.Database;
import simpledb.common.Permissions;
import simpledb.common.Utility;
import simpledb.storage.*;
import simpledb.transaction.TransactionId;

import java.util.Iterator;

public class TransactionTest extends TestUtil.CreateHeapFile {
    private PageId p0, p1, p2;
    private TransactionId tid1, tid2;

    // just so we have a pointer shorter than Database.getBufferPool()
    private BufferPool bp;

    /**
     * 为每个单元测试设置初始资源。
     */
    @Before
    public void setUp() throws Exception {
        super.setUp();

        // clear all state from the buffer pool
        bp = Database.resetBufferPool(BufferPool.DEFAULT_PAGES);

        // create a new empty HeapFile and populate it with three pages.
        // we should be able to add 504 tuples on an empty page.
        TransactionId tid = new TransactionId();
        for (int i = 0; i < 1025; ++i) {
            empty.insertTuple(tid, Utility.getHeapTuple(i, 2));
        }

        // if this fails, complain to the TA
        assertEquals(3, empty.numPages());

        this.p0 = new HeapPageId(empty.getId(), 0);
        this.p1 = new HeapPageId(empty.getId(), 1);
        this.p2 = new HeapPageId(empty.getId(), 2);
        this.tid1 = new TransactionId();
        this.tid2 = new TransactionId();

        // forget about locks associated to tid, so they don't conflict with
        // test cases
        bp.getPage(tid, p0, Permissions.READ_WRITE).markDirty(true, tid);
        bp.getPage(tid, p1, Permissions.READ_WRITE).markDirty(true, tid);
        bp.getPage(tid, p2, Permissions.READ_WRITE).markDirty(true, tid);
        bp.flushAllPages();
        bp = Database.resetBufferPool(BufferPool.DEFAULT_PAGES);
    }

    /**
     * BufferPool.transactionComplete()的单元测试。
     * 尝试获取一些锁，如果在transactionComplete()期间没有正确释放旧锁，这些锁会产生冲突。
     */
    @Test
    public void attemptTransactionTwice() throws Exception {
        bp.getPage(tid1, p0, Permissions.READ_ONLY);
        bp.getPage(tid1, p1, Permissions.READ_WRITE);
        bp.transactionComplete(tid1, true);

        bp.getPage(tid2, p0, Permissions.READ_WRITE);
        bp.getPage(tid2, p0, Permissions.READ_WRITE);
    }

    /**
     * BufferPool.transactionComplete()方法的通用单元测试代码，覆盖了提交和中止两种情况。
     * 验证提交操作能将更改持久化到磁盘，
     * 且中止操作能将页面恢复到之前在磁盘上的状态。
     */
    public void testTransactionComplete(boolean commit) throws Exception {
        HeapPage p = (HeapPage) bp.getPage(tid1, p2, Permissions.READ_WRITE);

        Tuple t = Utility.getHeapTuple(new int[]{6, 830});
        t.setRecordId(new RecordId(p2, 1));

        p.insertTuple(t);
        p.markDirty(true, tid1);
        bp.transactionComplete(tid1, commit);

        // now, flush the buffer pool and access the page again from disk.
        bp = Database.resetBufferPool(BufferPool.DEFAULT_PAGES);
        p = (HeapPage) bp.getPage(tid2, p2, Permissions.READ_WRITE);
        Iterator<Tuple> it = p.iterator();

        boolean found = false;
        while (it.hasNext()) {
            Tuple tup = it.next();
            IntField f0 = (IntField) tup.getField(0);
            IntField f1 = (IntField) tup.getField(1);

            if (f0.getValue() == 6 && f1.getValue() == 830) {
                found = true;
                break;
            }
        }

        assertEquals(commit, found);
    }

    /**
     * 对BufferPool.transactionComplete()方法的单元测试，假设提交。
     * 验证在已提交事务期间插入的元组是持久的
     */
    @Test
    public void commitTransaction() throws Exception {
        testTransactionComplete(true);
    }

    /**
     * 对BufferPool.transactionComplete()方法的单元测试，假设中止。
     * 验证在事务期间插入的元组被正确地回滚
     */
    @Test
    public void abortTransaction() throws Exception {
        testTransactionComplete(false);
    }

    /**
     * JUnit suite target
     */
    public static junit.framework.Test suite() {
        return new JUnit4TestAdapter(TransactionTest.class);
    }

}

