package simpledb.execution;

import simpledb.common.DbException;
import simpledb.common.Type;
import simpledb.storage.Tuple;
import simpledb.storage.TupleDesc;
import simpledb.storage.TupleIterator;
import simpledb.transaction.TransactionAbortedException;

import java.util.NoSuchElementException;


/**
 * 聚合操作符，用于计算聚合值（如求和、平均、最大值、最小值等）。
 * 注意：当前仅支持对单列进行聚合，并按单列分组。
 */
public class Aggregate extends Operator {

    private static final long serialVersionUID = 1L;

    /**
     * 子操作符
     */
    private OpIterator child;
    /**
     * 分组字段索引
     */
    private int groupField;
    /**
     * 聚合字段索引
     */
    private int aggregateField;
    /**
     * 聚合操作符
     */
    private Aggregator.Op op;
    /**
     * 元组描述
     */
    private TupleDesc tupleDesc;
    /**
     * 聚合器
     */
    private Aggregator aggregator;
    /**
     * 迭代器，用于遍历聚合结果
     */
    private OpIterator tupleIterator;

    /**
     * 构造函数
     * <p>
     * 实现提示：根据 afield 的类型，您需要构造一个{@link IntegerAggregator} 或 {@link StringAggregator} 来帮助实现 readNext() 方法。
     *
     * @param child  提供元组的操作迭代器
     * @param afield 计算聚合值的列
     * @param gfield 用于结果分组的列（无分组时为 -1）
     * @param aop    使用的聚合操作符
     */
    public Aggregate(OpIterator child, int afield, int gfield, Aggregator.Op aop) {
        this.child = child;
        this.aggregateField = afield;
        this.groupField = gfield;
        this.op = aop;
        initTupleDesc();
        initAggregator();
        initTupleIterator();
    }

    /**
     * 初始化元组描述
     */
    private void initTupleDesc() {
        TupleDesc childTd = child.getTupleDesc();
        String[] fieldNames;
        Type[] fieldTypes;
        if (groupField == Aggregator.NO_GROUPING) {
            fieldNames = new String[]{childTd.getFieldName(aggregateField)};
            fieldTypes = new Type[]{childTd.getFieldType(aggregateField)};
        } else {
            fieldNames = new String[]{childTd.getFieldName(groupField), childTd.getFieldName(aggregateField)};
            fieldTypes = new Type[]{childTd.getFieldType(groupField), childTd.getFieldType(aggregateField)};
        }
        this.tupleDesc = new TupleDesc(fieldTypes, fieldNames);
    }

    /**
     * 初始化聚合器
     */
    private void initAggregator() {
        // 根据聚合字段类型创建相应的聚合器
        Type groupFiledType = groupField == -1 ? null : child.getTupleDesc().getFieldType(groupField);
        Type aggregateFieldType = child.getTupleDesc().getFieldType(aggregateField);
        switch (aggregateFieldType) {
            case INT_TYPE:
                this.aggregator = new IntegerAggregator(groupField, groupFiledType, aggregateField, op);
                break;
            case STRING_TYPE:
                this.aggregator = new StringAggregator(groupField, groupFiledType, aggregateField, op);
                break;
            default:
                throw new IllegalArgumentException("Unsupported aggregate field type: " + aggregateFieldType);
        }
    }

    /**
     * 初始化聚合器
     */
    private void initTupleIterator() {
        try {
            child.open();
            while (child.hasNext()) {
                Tuple tuple = child.next();
                aggregator.mergeTupleIntoGroup(tuple);
            }
            tupleIterator = aggregator.iterator();
        } catch (DbException | TransactionAbortedException e) {
            throw new RuntimeException("Failed to init tupleIterator", e);
        } finally {
            child.close();
        }

    }

    /**
     * @return 如果该聚合操作包含分组，则返回输入元组中的分组字段索引，否则返回 {@link Aggregator#NO_GROUPING}
     */
    public int groupField() {
        return groupField;
    }

    /**
     * @return 如果该聚合操作包含分组，则返回输出元组中的分组字段名称，否则返回 null
     */
    public String groupFieldName() {
        return child.getTupleDesc().getFieldName(groupField);
    }

    /**
     * @return 返回聚合字段
     */
    public int aggregateField() {
        return aggregateField;
    }

    /**
     * @return 返回输出元组中的聚合字段名称
     */
    public String aggregateFieldName() {
        return child.getTupleDesc().getFieldName(aggregateField);
    }

    /**
     * @return 返回聚合操作符
     */
    public Aggregator.Op aggregateOp() {
        return op;
    }

    public static String nameOfAggregatorOp(Aggregator.Op aop) {
        return aop.toString();
    }

    public void open() throws NoSuchElementException, DbException, TransactionAbortedException {
        super.open();
        tupleIterator.open();
    }

    /**
     * 返回下一个元组。
     * 如果存在分组字段，则：第一个字段是分组依据字段，第二个字段是聚合计算结果。
     * 若无分组字段，则结果元组应只包含一个表示聚合结果的字段。
     * 当没有更多元组时返回null。
     */
    protected Tuple fetchNext() throws TransactionAbortedException, DbException {
        return tupleIterator.hasNext() ? tupleIterator.next() : null;
    }

    public void rewind() throws DbException, TransactionAbortedException {
        tupleIterator.rewind();
    }

    /**
     * 返回当前聚合操作的元组描述。
     * 若无分组字段，则只包含一个字段（聚合列）。
     * 若存在分组字段，则第一个字段为分组字段，第二个字段为聚合值列。
     * <p>
     * 聚合列的名称应具有描述性，格式示例：
     * "aggName(aop) (child_td.getFieldName(afield))"
     * 其中aop和afield来自构造函数，child_td表示子迭代器的元组描述。
     */
    public TupleDesc getTupleDesc() {
        return tupleDesc;
    }

    public void close() {
        super.close();
        tupleIterator.close();
    }

    @Override
    public OpIterator[] getChildren() {
        return new OpIterator[]{child};
    }

    @Override
    public void setChildren(OpIterator[] children) {
        if (children.length != 1) {
            throw new IllegalArgumentException("Aggregate operator should have only one child");
        }
        this.child = children[0];
    }

}
