package simpledb;

import java.util.Iterator;
import java.util.LinkedList;

import junit.framework.JUnit4TestAdapter;

import org.junit.Before;
import org.junit.Test;

import simpledb.TestUtil.SkeletonFile;
import simpledb.common.Database;
import simpledb.common.DbException;
import simpledb.common.Utility;
import simpledb.storage.HeapFile;
import simpledb.storage.HeapPage;
import simpledb.storage.HeapPageId;
import simpledb.storage.Tuple;
import simpledb.systemtest.SimpleDbTestBase;
import simpledb.systemtest.SystemTestUtil;
import simpledb.transaction.TransactionId;

import static org.junit.Assert.*;

public class HeapPageWriteTest extends SimpleDbTestBase {

    private HeapPageId pid;

    /**
     * 为每个单元测试设置初始资源。
     */
    @Before
    public void addTable() {
        this.pid = new HeapPageId(-1, -1);
        Database.getCatalog().addTable(new SkeletonFile(-1, Utility.getTupleDesc(2)), SystemTestUtil.getUUID());
    }

    /**
     * {@link HeapPage#isDirty()} 的单元测试
     */
    @Test
    public void testDirty() throws Exception {
        TransactionId tid = new TransactionId();
        HeapPage page = new HeapPage(pid, HeapPageReadTest.EXAMPLE_DATA);
        page.markDirty(true, tid);
        TransactionId dirtier = page.isDirty();
        assertTrue(dirtier != null);
        assertTrue(dirtier == tid);

        page.markDirty(false, tid);
        dirtier = page.isDirty();
        assertFalse(dirtier != null);
    }

    /**
     * {@link HeapPage#insertTuple(Tuple t)} 的单元测试
     */
    @Test
    public void addTuple() throws Exception {
        HeapPage page = new HeapPage(pid, HeapPageReadTest.EXAMPLE_DATA);
        int free = page.getNumEmptySlots();

        // 注意：这个嵌套循环的存在性检查效率较低，但对于504个槽位的情况影响不大
        for (int i = 0; i < free; ++i) {
            Tuple addition = Utility.getHeapTuple(i, 2);
            page.insertTuple(addition);
            assertEquals(free - i - 1, page.getNumEmptySlots());

            // 遍历迭代器以确认该元组确实存在于当前页面上
            Iterator<Tuple> it = page.iterator();
            boolean found = false;
            while (it.hasNext()) {
                Tuple tup = it.next();
                if (TestUtil.compareTuples(addition, tup)) {
                    found = true;

                    // 验证RecordId的有效性
                    assertEquals(page.getId(), tup.getRecordId().getPageId());
                    break;
                }
            }
            assertTrue(found);
        }

        // 现在该数据页应已写满
        try {
            page.insertTuple(Utility.getHeapTuple(0, 2));
            throw new Exception("page should be full; expected DbException");
        } catch (DbException e) {
            // explicitly ignored
        }
    }

    /**
     * {@link HeapPage#deleteTuple(Tuple t)} 的单元测试
     */
    @Test(expected = DbException.class)
    public void deleteNonexistentTuple() throws Exception {
        HeapPage page = new HeapPage(pid, HeapPageReadTest.EXAMPLE_DATA);
        page.deleteTuple(Utility.getHeapTuple(2, 2));
    }

    /**
     * {@link HeapPage#deleteTuple(Tuple t)} 的单元测试
     */
    @Test
    public void deleteTuple() throws Exception {
        HeapPage page = new HeapPage(pid, HeapPageReadTest.EXAMPLE_DATA);
        int free = page.getNumEmptySlots();

        // first, build a list of the tuples on the page.
        Iterator<Tuple> it = page.iterator();
        LinkedList<Tuple> tuples = new LinkedList<>();
        while (it.hasNext())
            tuples.add(it.next());
        Tuple first = tuples.getFirst();

        // now, delete them one-by-one from both the front and the end.
        int deleted = 0;
        while (tuples.size() > 0) {
            page.deleteTuple(tuples.removeFirst());
            page.deleteTuple(tuples.removeLast());
            deleted += 2;
            assertEquals(free + deleted, page.getNumEmptySlots());
        }

        // now, the page should be empty.
        try {
            page.deleteTuple(first);
            throw new Exception("page should be empty; expected DbException");
        } catch (DbException e) {
            // explicitly ignored
        }
    }

    /**
     * JUnit suite target
     */
    public static junit.framework.Test suite() {
        return new JUnit4TestAdapter(HeapPageWriteTest.class);
    }
}

