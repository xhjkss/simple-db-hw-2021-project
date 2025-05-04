package simpledb;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import junit.framework.JUnit4TestAdapter;

import org.junit.Before;
import org.junit.Test;

import simpledb.common.Type;
import simpledb.common.Utility;
import simpledb.execution.Aggregate;
import simpledb.execution.Aggregator;
import simpledb.execution.IntegerAggregator;
import simpledb.execution.OpIterator;
import simpledb.storage.Tuple;
import simpledb.storage.TupleDesc;
import simpledb.systemtest.SimpleDbTestBase;

public class AggregateTest extends SimpleDbTestBase {

    final int width1 = 2;
    OpIterator scan1;
    OpIterator scan2;
    OpIterator scan3;

    OpIterator sum;
    OpIterator sumstring;

    OpIterator avg;
    OpIterator max;
    OpIterator min;
    OpIterator count;

    /**
     * 初始化每个单元测试
     */
    @Before
    public void createTupleLists() {
        this.scan1 = TestUtil.createTupleList(width1,
                new int[]{1, 2,
                        1, 4,
                        1, 6,
                        3, 2,
                        3, 4,
                        3, 6,
                        5, 7});
        this.scan2 = TestUtil.createTupleList(width1,
                new Object[]{1, "a",
                        1, "a",
                        1, "a",
                        3, "a",
                        3, "a",
                        3, "a",
                        5, "a"});
        this.scan3 = TestUtil.createTupleList(width1,
                new Object[]{"a", 2,
                        "a", 4,
                        "a", 6,
                        "b", 2,
                        "b", 4,
                        "b", 6,
                        "c", 7});

        this.sum = TestUtil.createTupleList(width1,
                new int[]{1, 12,
                        3, 12,
                        5, 7});
        this.sumstring = TestUtil.createTupleList(width1,
                new Object[]{"a", 12,
                        "b", 12,
                        "c", 7});

        this.avg = TestUtil.createTupleList(width1,
                new int[]{1, 4,
                        3, 4,
                        5, 7});
        this.min = TestUtil.createTupleList(width1,
                new int[]{1, 2,
                        3, 2,
                        5, 7});
        this.max = TestUtil.createTupleList(width1,
                new int[]{1, 6,
                        3, 6,
                        5, 7});
        this.count = TestUtil.createTupleList(width1,
                new int[]{1, 3,
                        3, 3,
                        5, 1});

    }

    /**
     * {@link Aggregate#getTupleDesc()} 的单元测试
     */
    @Test
    public void getTupleDesc() {
        // Int, Int TupleDesc
        Aggregate op = new Aggregate(scan1, 0, 0,
                Aggregator.Op.MIN);
        TupleDesc expected = Utility.getTupleDesc(2);
        TupleDesc actual = op.getTupleDesc();
        assertEquals(expected, actual);

        // Int, String TupleDesc
        // We group by the String field, returning <String, Count> tuples.
        op = new Aggregate(scan2, 0, 1,
                Aggregator.Op.COUNT);
        expected = new TupleDesc(new Type[]{Type.STRING_TYPE, Type.INT_TYPE});
        actual = op.getTupleDesc();
        assertEquals(expected, actual);
    }

    /**
     * {@link Aggregate#rewind()} 的单元测试
     */
    @Test
    public void rewind() throws Exception {
        Aggregate op = new Aggregate(scan1, 1, 0,
                Aggregator.Op.MIN);
        op.open();
        while (op.hasNext()) {
            assertNotNull(op.next());
        }
        assertTrue(TestUtil.checkExhausted(op));

        op.rewind();
        min.open();
        TestUtil.matchAllTuples(min, op);
    }

    /**
     * {@link Aggregate#next()} 的单元测试，使用字符串类型的计数聚合
     */
    @Test
    public void countStringAggregate() throws Exception {
        Aggregate op = new Aggregate(scan2, 1, 0,
                Aggregator.Op.COUNT);
        op.open();
        count.open();
        TestUtil.matchAllTuples(count, op);
    }

    /**
     * {@link Aggregate#next()} 的单元测试，使用字符串类型的计数聚合
     */
    @Test
    public void sumStringGroupBy() throws Exception {
        Aggregate op = new Aggregate(scan3, 1, 0,
                Aggregator.Op.SUM);
        op.open();
        sumstring.open();
        TestUtil.matchAllTuples(sumstring, op);
    }

    /**
     * {@link Aggregate#next()} 的单元测试，使用求和聚合
     */
    @Test
    public void sumAggregate() throws Exception {
        Aggregate op = new Aggregate(scan1, 1, 0,
                Aggregator.Op.SUM);
        op.open();
        sum.open();
        TestUtil.matchAllTuples(sum, op);
    }

    /**
     * {@link Aggregate#next()} 的单元测试，使用平均值聚合
     */
    @Test
    public void avgAggregate() throws Exception {
        Aggregate op = new Aggregate(scan1, 1, 0,
                Aggregator.Op.AVG);
        op.open();
        avg.open();
        TestUtil.matchAllTuples(avg, op);
    }

    /**
     * {@link Aggregate#next()} 的单元测试，使用最大值聚合
     */
    @Test
    public void maxAggregate() throws Exception {
        Aggregate op = new Aggregate(scan1, 1, 0,
                Aggregator.Op.MAX);
        op.open();
        max.open();
        TestUtil.matchAllTuples(max, op);
    }

    /**
     * {@link Aggregate#next()} 的单元测试，使用最小值聚合
     */
    @Test
    public void minAggregate() throws Exception {
        Aggregate op = new Aggregate(scan1, 1, 0,
                Aggregator.Op.MIN);
        op.open();
        min.open();
        TestUtil.matchAllTuples(min, op);
    }

    /**
     * JUnit suite target
     */
    public static junit.framework.Test suite() {
        return new JUnit4TestAdapter(AggregateTest.class);
    }
}

