package simpledb;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import junit.framework.JUnit4TestAdapter;

import org.junit.Before;
import org.junit.Test;

import simpledb.common.Utility;
import simpledb.execution.Filter;
import simpledb.execution.JoinPredicate;
import simpledb.execution.OpIterator;
import simpledb.execution.Predicate;
import simpledb.storage.Tuple;
import simpledb.storage.TupleDesc;
import simpledb.systemtest.SimpleDbTestBase;

public class FilterTest extends SimpleDbTestBase {

    final int testWidth = 3;
    OpIterator scan;

    /**
     * 初始化每个单元测试
     */
    @Before
    public void setUp() {
        this.scan = new TestUtil.MockScan(-5, 5, testWidth);
    }

    /**
     * {@link Filter#getTupleDesc()} 的单元测试
     */
    @Test
    public void getTupleDesc() {
        Predicate pred = new Predicate(0, Predicate.Op.EQUALS, TestUtil.getField(0));
        Filter op = new Filter(pred, scan);
        TupleDesc expected = Utility.getTupleDesc(testWidth);
        TupleDesc actual = op.getTupleDesc();
        assertEquals(expected, actual);
    }

    /**
     * {@link Filter#rewind()} 的单元测试
     */
    @Test
    public void rewind() throws Exception {
        Predicate pred = new Predicate(0, Predicate.Op.EQUALS, TestUtil.getField(0));
        Filter op = new Filter(pred, scan);
        op.open();
        assertTrue(op.hasNext());
        assertNotNull(op.next());
        assertTrue(TestUtil.checkExhausted(op));

        op.rewind();
        Tuple expected = Utility.getHeapTuple(0, testWidth);
        Tuple actual = op.next();
        assertTrue(TestUtil.compareTuples(expected, actual));
        op.close();
    }

    /**
     * 测试 {@link Filter#next()} 方法（使用 < 谓词过滤某些元组）
     */
    @Test
    public void filterSomeLessThan() throws Exception {
        Predicate pred;
        pred = new Predicate(0, Predicate.Op.LESS_THAN, TestUtil.getField(2));
        Filter op = new Filter(pred, scan);
        TestUtil.MockScan expectedOut = new TestUtil.MockScan(-5, 2, testWidth);
        op.open();
        TestUtil.compareDbIterators(op, expectedOut);
        op.close();
    }

    /**
     * 测试 {@link Filter#next()} 方法（使用 < 谓词过滤所有数据）
     */
    @Test
    public void filterAllLessThan() throws Exception {
        Predicate pred;
        pred = new Predicate(0, Predicate.Op.LESS_THAN, TestUtil.getField(-5));
        Filter op = new Filter(pred, scan);
        op.open();
        assertTrue(TestUtil.checkExhausted(op));
        op.close();
    }

    /**
     * 测试 {@link Filter#next()} 方法（使用 = 谓词）
     */
    @Test
    public void filterEqual() throws Exception {
        Predicate pred;
        this.scan = new TestUtil.MockScan(-5, 5, testWidth);
        pred = new Predicate(0, Predicate.Op.EQUALS, TestUtil.getField(-5));
        Filter op = new Filter(pred, scan);
        op.open();
        assertTrue(TestUtil.compareTuples(Utility.getHeapTuple(-5, testWidth),
                op.next()));
        op.close();

        this.scan = new TestUtil.MockScan(-5, 5, testWidth);
        pred = new Predicate(0, Predicate.Op.EQUALS, TestUtil.getField(0));
        op = new Filter(pred, scan);
        op.open();
        assertTrue(TestUtil.compareTuples(Utility.getHeapTuple(0, testWidth),
                op.next()));
        op.close();

        this.scan = new TestUtil.MockScan(-5, 5, testWidth);
        pred = new Predicate(0, Predicate.Op.EQUALS, TestUtil.getField(4));
        op = new Filter(pred, scan);
        op.open();
        assertTrue(TestUtil.compareTuples(Utility.getHeapTuple(4, testWidth),
                op.next()));
        op.close();
    }

    /**
     * 测试 {@link Filter#next()} 方法（使用 = 谓词且不传递任何元组）
     */
    @Test
    public void filterEqualNoTuples() throws Exception {
        Predicate pred;
        pred = new Predicate(0, Predicate.Op.EQUALS, TestUtil.getField(5));
        Filter op = new Filter(pred, scan);
        op.open();
        TestUtil.checkExhausted(op);
        op.close();
    }

    /**
     * JUnit suite target
     */
    public static junit.framework.Test suite() {
        return new JUnit4TestAdapter(FilterTest.class);
    }
}

