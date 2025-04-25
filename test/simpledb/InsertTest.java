package simpledb;

import org.junit.Before;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import junit.framework.JUnit4TestAdapter;
import simpledb.common.Utility;
import simpledb.execution.Filter;
import simpledb.execution.Insert;
import simpledb.execution.OpIterator;
import simpledb.storage.TupleDesc;
import simpledb.transaction.TransactionId;

/**
 * 我们保留了对HeapFile和HeapPage更全面的插入测试，当前测试集仅为表面性检测。
 */
public class InsertTest extends TestUtil.CreateHeapFile {

    private OpIterator scan1;
    private TransactionId tid;

    /**
     * 初始化每个单元测试
     */
    @Before
    public void setUp() throws Exception {
        super.setUp();
        this.scan1 = TestUtil.createTupleList(2,
                new int[]{1, 2,
                        1, 4,
                        1, 6,
                        3, 2,
                        3, 4,
                        3, 6,
                        5, 7});
        tid = new TransactionId();
    }

    /**
     * 测试 {@link Insert#getTupleDesc()} 方法
     */
    @Test
    public void getTupleDesc() throws Exception {
        Insert op = new Insert(tid, scan1, empty.getId());
        TupleDesc expected = Utility.getTupleDesc(1);
        TupleDesc actual = op.getTupleDesc();
        assertEquals(expected, actual);
    }

    /**
     * 测试 {@link Insert#next()} 方法，向空文件插入元素
     */
    @Test
    public void getNext() throws Exception {
        Insert op = new Insert(tid, scan1, empty.getId());
        op.open();
        assertTrue(TestUtil.compareTuples(
                Utility.getHeapTuple(7, 1), // the length of scan1
                op.next()));

        // we should fit on one page
        assertEquals(1, empty.numPages());
    }

    /**
     * JUnit suite target
     */
    public static junit.framework.Test suite() {
        return new JUnit4TestAdapter(InsertTest.class);
    }
}

