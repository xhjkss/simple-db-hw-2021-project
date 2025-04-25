package simpledb.execution;

import simpledb.common.Type;
import simpledb.storage.*;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

/**
 * 提供对一组StringFields执行聚合计算的能力。
 */
public class StringAggregator implements Aggregator {

    private static final long serialVersionUID = 1L;

    /**
     * 分组字段索引
     */
    private int groupField;

    /**
     * 分组字段类型
     */
    private Type groupFieldType;

    /**
     * 聚合字段索引
     */
    private int aggregateField;

    /**
     * 聚合操作符
     */
    private Op op;

    /**
     * 计数分组聚合结果
     */
    private Map<Field, Integer> countGroupResults;
    /**
     * 计数无分组聚合结果
     */
    private Integer countResult = 0;

    /**
     * 聚合运算构造函数
     *
     * @param gbfield     元组中分组字段的0基索引，若无分组则为NO_GROUPING
     * @param gbfieldtype 分组字段类型（例如Type.STRING_TYPE），若无分组则为null
     * @param afield      元组中聚合字段的0基索引
     * @param what        使用的聚合运算符 —— 仅支持COUNT
     * @throws IllegalArgumentException 如果what != COUNT时抛出
     */
    public StringAggregator(int gbfield, Type gbfieldtype, int afield, Op what) {
        this.groupField = gbfield;
        this.groupFieldType = gbfieldtype;
        this.aggregateField = afield;
        this.op = what;
    }

    /**
     * 将新元组合并到聚合结果中，并按构造函数指定的规则进行分组
     *
     * @param tup 包含聚合字段和分组字段的元组
     */
    public void mergeTupleIntoGroup(Tuple tup) {
        if (op != Op.COUNT) {
            throw new IllegalArgumentException("不支持的聚合操作");
        }
        // 处理无分组情况
        if (groupField == NO_GROUPING) {
            Field field = tup.getField(aggregateField);
            if (field.getType() != Type.STRING_TYPE) {
                throw new IllegalArgumentException("该tuple的指定列不是Type.STRING_TYPE类型");
            }
            countResult++;
        } else {
            // 处理有分组情况
            if (countGroupResults == null) {
                countGroupResults = new HashMap<>();
            }
            // 获取当前元组的分组字段
            Field groupField = tup.getField(this.groupField);
            if (groupField.getType() != groupFieldType) {
                throw new IllegalArgumentException("该tuple的分组字段类型不匹配");
            }
            // 获取当前元组的聚合字段
            Field aggregateField = tup.getField(this.aggregateField);
            if (aggregateField.getType() != Type.STRING_TYPE) {
                throw new IllegalArgumentException("该tuple的聚合字段类型不匹配");
            }
            // 更新分组聚合结果
            if (countGroupResults.containsKey(groupField)) {
                Integer currentCount = countGroupResults.get(groupField);
                currentCount++;
                // TODO:这里一定要放入map，因为Integer是不可变类型。currentCount++后，只是当前作用域的currentCount变量指向了新的对象，而原来map中的对象没有变
                countGroupResults.put(groupField, currentCount);
            } else {
                countGroupResults.put(groupField, 1);
            }
        }
    }

    /**
     * 创建遍历分组聚合结果的操作迭代器。
     *
     * @return 返回OpIterator，其元组内容为：
     * - 启用分组时：(分组值, 聚合值) 组合
     * - 无分组时： 单个(聚合值)
     * 聚合值的具体类型由构造函数中指定的聚合操作类型决定。
     */
    public OpIterator iterator() {
        if (op != Op.COUNT) {
            throw new IllegalArgumentException("不支持的聚合操作");
        }
        // 处理无分组情况
        if (groupField == NO_GROUPING) {
            TupleDesc tupleDesc = new TupleDesc(new Type[]{Type.INT_TYPE}, new String[]{"count"});
            Tuple tuple = new Tuple(tupleDesc);
            tuple.setField(0, new IntField(countResult));
            return new TupleIterator(tupleDesc, Arrays.asList(tuple));
        } else {
            // 处理有分组情况
            TupleDesc tupleDesc = new TupleDesc(new Type[]{groupFieldType, Type.INT_TYPE}, new String[]{"groupValue", "count"});
            ArrayList<Tuple> tuples = new ArrayList<>();
            for (Map.Entry<Field, Integer> entry : countGroupResults.entrySet()) {
                Field groupValue = entry.getKey();
                Integer countValue = entry.getValue();
                Tuple tuple = new Tuple(tupleDesc);
                tuple.setField(0, groupValue);
                tuple.setField(1, new IntField(countValue));
                tuples.add(tuple);
            }
            return new TupleIterator(tupleDesc, tuples);
        }
    }

}
