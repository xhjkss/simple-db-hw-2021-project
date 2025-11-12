package simpledb.systemtest;

import simpledb.common.Database;
import simpledb.execution.IndexPredicate;
import simpledb.index.BTreeFile;
import simpledb.index.BTreeUtility;
import simpledb.storage.*;

import static org.junit.Assert.*;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ArrayBlockingQueue;

import org.junit.After;
import org.junit.Test;

import simpledb.index.BTreeUtility.*;
import simpledb.execution.Predicate.Op;
import simpledb.transaction.TransactionId;

/**
 * B树的系统测试
 */
public class BTreeTest extends SimpleDbTestBase {
    private final static Random r = new Random();

    private static final int POLL_INTERVAL = 100;

    /**
     * 辅助方法，用于简化启动BTreeInserter线程的语法。
     * 参数直接传递给BTreeInserter构造函数。
     */
    public BTreeInserter startInserter(BTreeFile bf, int[] tupdata, BlockingQueue<List<Integer>> insertedTuples) {
        BTreeInserter bi = new BTreeInserter(bf, tupdata, insertedTuples);
        bi.start();
        return bi;
    }

    /**
     * 辅助方法，用于简化启动BTreeDeleter线程的语法。
     * 参数直接传递给BTreeDeleter构造函数。
     */
    public BTreeDeleter startDeleter(BTreeFile bf, BlockingQueue<List<Integer>> insertedTuples) {
        BTreeDeleter bd = new BTreeDeleter(bf, insertedTuples);
        bd.start();
        return bd;
    }

    private void waitForInserterThreads(List<BTreeInserter> insertThreads)
            throws Exception {
        Thread.sleep(POLL_INTERVAL);
        for (BTreeInserter thread : insertThreads) {
            while (!thread.succeeded() && thread.getError() == null) {
                Thread.sleep(POLL_INTERVAL);
            }
        }
    }

    private void waitForDeleterThreads(List<BTreeDeleter> deleteThreads)
            throws Exception {
        Thread.sleep(POLL_INTERVAL);
        for (BTreeDeleter thread : deleteThreads) {
            while (!thread.succeeded() && thread.getError() == null) {
                Thread.sleep(POLL_INTERVAL);
            }
        }
    }

    private int[] getRandomTupleData() {
        int item1 = r.nextInt(BTreeUtility.MAX_RAND_VALUE);
        int item2 = r.nextInt(BTreeUtility.MAX_RAND_VALUE);
        return new int[]{item1, item2};
    }

    @After
    public void tearDown() {
        // 将页面大小重置回默认值
        BufferPool.resetPageSize();
        Database.reset();
    }

    /**
     * 测试在多线程中进行大量插入和删除操作是否正常工作
     */
    @Test
    public void testBigFile() throws Exception {
        // 对于这个测试，我们将减小缓冲池页面的大小
        BufferPool.setPageSize(1024);

        // 这应该创建一个B+树，其中第二层的内部页面和第三层的叶子页面都是紧凑的
        System.out.println("Creating large random B+ tree...");
        List<List<Integer>> tuples = new ArrayList<>();
        BTreeFile bf = BTreeUtility.createRandomBTreeFile(2, 31000, null, tuples, 0);

        // 我们需要为这个测试在缓冲池中分配更多空间
        Database.resetBufferPool(500);

        BlockingQueue<List<Integer>> insertedTuples = new ArrayBlockingQueue<>(100000);
        insertedTuples.addAll(tuples);
        assertEquals(31000, insertedTuples.size());
        int size = insertedTuples.size();

        // 现在插入一些随机元组
        System.out.println("Inserting tuples...");
        List<BTreeInserter> insertThreads = new ArrayList<>();
        for (int i = 0; i < 200; i++) {
            BTreeInserter bi = startInserter(bf, getRandomTupleData(), insertedTuples);
            insertThreads.add(bi);
            // 前几次插入将导致页面分裂，所以给它们多一点时间以避免过多的死锁情况
            Thread.sleep(r.nextInt(POLL_INTERVAL));
        }

        for (int i = 0; i < 800; i++) {
            BTreeInserter bi = startInserter(bf, getRandomTupleData(), insertedTuples);
            insertThreads.add(bi);
        }

        // 等待所有线程完成
        waitForInserterThreads(insertThreads);
        assertTrue(insertedTuples.size() > size);

        // now insert and delete tuples at the same time
        System.out.println("Inserting and deleting tuples...");
        List<BTreeDeleter> deleteThreads = new ArrayList<>();
        for (BTreeInserter thread : insertThreads) {
            thread.rerun(bf, getRandomTupleData(), insertedTuples);
            BTreeDeleter bd = startDeleter(bf, insertedTuples);
            deleteThreads.add(bd);
        }

        // 等待所有线程完成
        waitForInserterThreads(insertThreads);
        waitForDeleterThreads(deleteThreads);
        int numPages = bf.numPages();
        size = insertedTuples.size();

        // 现在同时插入和删除元组
        System.out.println("Deleting tuples...");
        for (int i = 0; i < 10; i++) {
            for (BTreeDeleter thread : deleteThreads) {
                thread.rerun(bf, insertedTuples);
            }

            // 等待所有线程完成
            waitForDeleterThreads(deleteThreads);
        }
        assertTrue(insertedTuples.size() < size);
        size = insertedTuples.size();

        // 现在再次插入一堆随机元组
        System.out.println("Inserting tuples...");
        for (int i = 0; i < 10; i++) {
            for (BTreeInserter thread : insertThreads) {
                thread.rerun(bf, getRandomTupleData(), insertedTuples);
            }

            // 等待所有线程完成
            waitForInserterThreads(insertThreads);
        }
        assertTrue(insertedTuples.size() > size);
        size = insertedTuples.size();
        // 我们应该重用已删除的页面
        assertTrue(bf.numPages() < numPages + 20);

        // 终止所有线程
        insertThreads = null;
        deleteThreads = null;

        List<List<Integer>> tuplesList = new ArrayList<>(insertedTuples);
        TransactionId tid = new TransactionId();

        // 首先查找随机元组并确保我们能找到它们
        System.out.println("Searching for tuples...");
        for (int i = 0; i < 10000; i++) {
            int rand = r.nextInt(insertedTuples.size());
            List<Integer> tuple = tuplesList.get(rand);
            IntField randKey = new IntField(tuple.get(bf.keyField()));
            IndexPredicate ipred = new IndexPredicate(Op.EQUALS, randKey);
            DbFileIterator it = bf.indexIterator(tid, ipred);
            it.open();
            boolean found = false;
            while (it.hasNext()) {
                Tuple t = it.next();
                if (tuple.equals(SystemTestUtil.tupleToList(t))) {
                    found = true;
                    break;
                }
            }
            assertTrue(found);
            it.close();
        }

        // 现在确保所有元组都是有序的并且数量正确
        System.out.println("Performing sanity checks...");
        DbFileIterator it = bf.iterator(tid);
        Field prev = null;
        it.open();
        int count = 0;
        while (it.hasNext()) {
            Tuple t = it.next();
            if (prev != null) {
                assertTrue(t.getField(bf.keyField()).compare(Op.GREATER_THAN_OR_EQ, prev));
            }
            prev = t.getField(bf.keyField());
            count++;
        }
        it.close();
        assertEquals(count, tuplesList.size());
        Database.getBufferPool().transactionComplete(tid);

        // 将页面大小重置回默认值
        BufferPool.resetPageSize();
    }

    /**
     * Make test compatible with older version of ant.
     */
    public static junit.framework.Test suite() {
        return new junit.framework.JUnit4TestAdapter(BTreeTest.class);
    }
}
