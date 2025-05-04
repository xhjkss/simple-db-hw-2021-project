package simpledb;

import org.junit.Before;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import junit.framework.JUnit4TestAdapter;
import simpledb.common.Database;
import simpledb.common.Permissions;
import simpledb.common.Utility;
import simpledb.storage.BufferPool;
import simpledb.storage.HeapPageId;
import simpledb.storage.PageId;
import simpledb.transaction.TransactionId;

public class LockingTest extends TestUtil.CreateHeapFile {
    private PageId p0;
    private PageId p1;
    private TransactionId tid1, tid2;

    /**
     * 检查锁争用状态之前需要等待的时间，单位为毫秒
     */
    private static final int TIMEOUT = 100;

    // just so we have a pointer shorter than Database.getBufferPool()
    private BufferPool bp;

    /**
     * 每个单元测试设置初始资源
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
        PageId p2 = new HeapPageId(empty.getId(), 2);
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
     * BufferPool.getPage()的通用单元测试结构，假定使用锁机制
     *
     * @param tid1     第一个事务ID
     * @param pid1     第一个要加锁的页面
     * @param perm1    第一个页面的锁类型
     * @param tid2     第二个事务ID
     * @param pid2     第二个要加锁的页面
     * @param perm2    第二个页面的锁类型
     * @param expected 如果我们期望第二次获取锁成功则为true；否则为false
     */
    public void metaLockTester(
            TransactionId tid1, PageId pid1, Permissions perm1,
            TransactionId tid2, PageId pid2, Permissions perm2,
            boolean expected) throws Exception {

        bp.getPage(tid1, pid1, perm1);
        grabLock(tid2, pid2, perm2, expected);
    }

    /**
     * 在新线程中获取额外锁的通用单元测试结构
     *
     * @param tid      事务ID
     * @param pid      要加锁的第一个页面
     * @param perm     期望获取的锁类型
     * @param expected 如果我们期望获取锁成功则为true；否则为false
     */
    public void grabLock(TransactionId tid, PageId pid, Permissions perm,
                         boolean expected) throws Exception {

        TestUtil.LockGrabber t = new TestUtil.LockGrabber(tid, pid, perm);
        t.start();

        // if we don't have the lock after TIMEOUT, we assume blocking.
        Thread.sleep(TIMEOUT);
        assertEquals(expected, t.acquired());

        // TODO(ghuo): yes, stop() is evil, but this is unit test cleanup
        t.stop();
    }

    /**
     * BufferPool.getPage()的单元测试，假定使用锁机制。
     * 在同一个页面上获取两个读锁。
     */
    @Test
    public void acquireReadLocksOnSamePage() throws Exception {
        metaLockTester(tid1, p0, Permissions.READ_ONLY,
                tid2, p0, Permissions.READ_ONLY, true);
    }

    /**
     * BufferPool.getPage()的单元测试，假定使用锁机制。
     * 按顺序在同一个页面上获取一个读锁和一个写锁。
     */
    @Test
    public void acquireReadWriteLocksOnSamePage() throws Exception {
        metaLockTester(tid1, p0, Permissions.READ_ONLY,
                tid2, p0, Permissions.READ_WRITE, false);
    }

    /**
     * BufferPool.getPage()的单元测试，假定使用锁机制。
     * 按顺序在同一个页面上获取一个写锁和一个读锁。
     */
    @Test
    public void acquireWriteReadLocksOnSamePage() throws Exception {
        metaLockTester(tid1, p0, Permissions.READ_WRITE,
                tid2, p0, Permissions.READ_ONLY, false);
    }

    /**
     * BufferPool.getPage()的单元测试，假定使用锁机制。
     * 在不同页面上获取一个读锁和一个写锁。
     */
    @Test
    public void acquireReadWriteLocksOnTwoPages() throws Exception {
        metaLockTester(tid1, p0, Permissions.READ_ONLY,
                tid2, p1, Permissions.READ_WRITE, true);
    }

    /**
     * BufferPool.getPage()的单元测试，假定使用锁机制。
     * 在不同页面上获取写锁。
     */
    @Test
    public void acquireWriteLocksOnTwoPages() throws Exception {
        metaLockTester(tid1, p0, Permissions.READ_WRITE,
                tid2, p1, Permissions.READ_WRITE, true);
    }

    /**
     * BufferPool.getPage()的单元测试，假定使用锁机制。
     * 在不同页面上获取读锁。
     */
    @Test
    public void acquireReadLocksOnTwoPages() throws Exception {
        metaLockTester(tid1, p0, Permissions.READ_ONLY,
                tid2, p1, Permissions.READ_ONLY, true);
    }

    /**
     * BufferPool.getPage()的单元测试，假定使用锁机制。
     * 尝试锁升级。
     */
    @Test
    public void lockUpgrade() throws Exception {
        metaLockTester(tid1, p0, Permissions.READ_ONLY,
                tid1, p0, Permissions.READ_WRITE, true);
        metaLockTester(tid2, p1, Permissions.READ_ONLY,
                tid2, p1, Permissions.READ_WRITE, true);
    }

    /**
     * BufferPool.getPage()的单元测试，假定使用锁机制。
     * 单个事务在已经拥有写锁的情况下应该能够获取读锁。
     */
    @Test
    public void acquireWriteAndReadLocks() throws Exception {
        metaLockTester(tid1, p0, Permissions.READ_WRITE,
                tid1, p0, Permissions.READ_ONLY, true);
    }

    /**
     * BufferPool.getPage()的单元测试，假定使用锁机制。
     * 单个事务在已经拥有写锁的情况下应该能够获取读锁。
     */
    @Test
    public void acquireThenRelease() throws Exception {
        bp.getPage(tid1, p0, Permissions.READ_WRITE);
        bp.unsafeReleasePage(tid1, p0);
        bp.getPage(tid2, p0, Permissions.READ_WRITE);

        bp.getPage(tid2, p1, Permissions.READ_WRITE);
        bp.unsafeReleasePage(tid2, p1);
        bp.getPage(tid1, p1, Permissions.READ_WRITE);
    }

    /**
     * JUnit suite target
     */
    public static junit.framework.Test suite() {
        return new JUnit4TestAdapter(LockingTest.class);
    }

}

