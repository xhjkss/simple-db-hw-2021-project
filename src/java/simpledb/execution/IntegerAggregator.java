package simpledb.execution;

import simpledb.common.Type;
import simpledb.storage.*;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

/**
 * 提供对一组IntFields进行聚合计算的能力。
 */
public class IntegerAggregator implements Aggregator {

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
     * 最小值分组聚合结果
     */
    private Map<Field, Integer> minGroupResults;
    /**
     * 最小值无分组聚合结果
     */
    private Integer minResult = Integer.MAX_VALUE;

    /**
     * 最大值分组聚合结果
     */
    private Map<Field, Integer> maxGroupResults;
    /**
     * 最大值无分组聚合结果
     */
    private Integer maxResult = Integer.MIN_VALUE;

    /**
     * 求和分组聚合结果
     */
    private Map<Field, Integer> sumGroupResults;
    /**
     * 求和无分组聚合结果
     */
    private Integer sumResult = 0;

    /**
     * 平均值分组聚合结果
     */
    private Map<Field, SumCountPair> avgGroupResults;
    /**
     * 平均值无分组聚合结果
     */
    private SumCountPair avgResult = new SumCountPair();

    /**
     * 计数分组聚合结果
     */
    private Map<Field, Integer> countGroupResults;
    /**
     * 计数无分组聚合结果
     */
    private Integer countResult = 0;


    /**
     * 平均值分组聚合结果辅助类
     */
    private class SumCountPair {
        /**
         * 当前分组的总和
         */
        private Integer sum;
        /**
         * 当前分组的元组个数
         */
        private Integer count;

        private SumCountPair() {
            // 初始化总和和计数
            this.sum = 0;
            this.count = 0;
        }
    }


    /**
     * 聚合操作构造函数
     *
     * @param gbfield     元组中分组字段的0基索引，若无分组则为NO_GROUPING
     * @param gbfieldtype 分组字段类型（如Type.INT_TYPE），若无分组则为null
     * @param afield      元组中聚合字段的0基索引
     * @param what        聚合操作符
     */
    public IntegerAggregator(int gbfield, Type gbfieldtype, int afield, Op what) {
        this.groupField = gbfield;
        this.groupFieldType = gbfieldtype;
        this.aggregateField = afield;
        this.op = what;
    }

    /**
     * 将新元组合并到聚合结果中，按照构造函数指定的方式进行分组
     *
     * @param tup 包含聚合字段和分组字段的元组
     */
    public void mergeTupleIntoGroup(Tuple tup) {
        switch (op) {
            case MIN:
                // 处理最小值聚合
                mergeTupleIntoGroupToAggregateMin(tup);
                break;
            case MAX:
                // 处理最大值聚合
                mergeTupleIntoGroupToAggregateMax(tup);
                break;
            case SUM:
                // 处理求和聚合
                mergeTupleIntoGroupToAggregateSum(tup);
                break;
            case AVG:
                // 处理平均值聚合
                mergeTupleIntoGroupToAggregateAvg(tup);
                break;
            case COUNT:
                // 处理计数聚合
                mergeTupleIntoGroupToAggregateCount(tup);
                break;
            case SC_AVG:
                // 处理分布式平均值聚合
                throw new UnsupportedOperationException("Unsupported aggregation operation: " + op);
            case SUM_COUNT:
                // 处理同时计算总和与计数的聚合
                throw new UnsupportedOperationException("Unsupported aggregation operation: " + op);
            default:
                throw new UnsupportedOperationException("Unsupported aggregation operation: " + op);
        }
    }

    /**
     * 将新元组合并到指定分组值的聚合结果中，进行最小值聚合。
     *
     * @param tup
     */
    private void mergeTupleIntoGroupToAggregateMin(Tuple tup) {
        // 处理无分组情况
        if (groupField == NO_GROUPING) {
            Field field = tup.getField(aggregateField);
            if (field.getType() != Type.INT_TYPE) {
                throw new IllegalArgumentException("该tuple的指定列不是Type.INT_TYPE类型");
            }
            int fieldValue = ((IntField) field).getValue();
            minResult = Integer.min(minResult, fieldValue);
        } else {
            // 处理有分组情况
            if (minGroupResults == null) {
                minGroupResults = new HashMap<>();
            }
            // 获取当前元组的分组字段
            Field groupField = tup.getField(this.groupField);
            if (groupField.getType() != groupFieldType) {
                throw new IllegalArgumentException("该tuple的分组字段类型不匹配");
            }
            // 获取当前元组的聚合字段
            Field aggregateField = tup.getField(this.aggregateField);
            if (aggregateField.getType() != Type.INT_TYPE) {
                throw new IllegalArgumentException("该tuple的聚合字段类型不匹配");
            }
            int aggregateFieldValue = ((IntField) aggregateField).getValue();
            // 更新分组聚合结果
            if (minGroupResults.containsKey(groupField)) {
                Integer currentMin = minGroupResults.get(groupField);
                minGroupResults.put(groupField, Integer.min(currentMin, aggregateFieldValue));
            } else {
                minGroupResults.put(groupField, aggregateFieldValue);
            }
        }
    }

    /**
     * 将新元组合并到指定分组值的聚合结果中，进行最大值聚合。
     *
     * @param tup
     */
    private void mergeTupleIntoGroupToAggregateMax(Tuple tup) {
        // 处理无分组情况
        if (groupField == NO_GROUPING) {
            Field field = tup.getField(aggregateField);
            if (field.getType() != Type.INT_TYPE) {
                throw new IllegalArgumentException("该tuple的指定列不是Type.INT_TYPE类型");
            }
            int fieldValue = ((IntField) field).getValue();
            maxResult = Integer.max(maxResult, fieldValue);
        } else {
            // 处理有分组情况
            if (maxGroupResults == null) {
                maxGroupResults = new HashMap<>();
            }
            // 获取当前元组的分组字段
            Field groupField = tup.getField(this.groupField);
            if (groupField.getType() != groupFieldType) {
                throw new IllegalArgumentException("该tuple的分组字段类型不匹配");
            }
            // 获取当前元组的聚合字段
            Field aggregateField = tup.getField(this.aggregateField);
            if (aggregateField.getType() != Type.INT_TYPE) {
                throw new IllegalArgumentException("该tuple的聚合字段类型不匹配");
            }
            int aggregateFieldValue = ((IntField) aggregateField).getValue();
            // 更新分组聚合结果
            if (maxGroupResults.containsKey(groupField)) {
                Integer currentMax = maxGroupResults.get(groupField);
                maxGroupResults.put(groupField, Integer.max(currentMax, aggregateFieldValue));
            } else {
                maxGroupResults.put(groupField, aggregateFieldValue);
            }
        }
    }

    /**
     * 将新元组合并到指定分组值的聚合结果中，进行求和聚合。
     *
     * @param tup
     */
    private void mergeTupleIntoGroupToAggregateSum(Tuple tup) {
        // 处理无分组情况
        if (groupField == NO_GROUPING) {
            Field field = tup.getField(aggregateField);
            if (field.getType() != Type.INT_TYPE) {
                throw new IllegalArgumentException("该tuple的指定列不是Type.INT_TYPE类型");
            }
            int fieldValue = ((IntField) field).getValue();
            sumResult += fieldValue;
        } else {
            // 处理有分组情况
            if (sumGroupResults == null) {
                sumGroupResults = new HashMap<>();
            }
            // 获取当前元组的分组字段
            Field groupField = tup.getField(this.groupField);
            if (groupField.getType() != groupFieldType) {
                throw new IllegalArgumentException("该tuple的分组字段类型不匹配");
            }
            // 获取当前元组的聚合字段
            Field aggregateField = tup.getField(this.aggregateField);
            if (aggregateField.getType() != Type.INT_TYPE) {
                throw new IllegalArgumentException("该tuple的聚合字段类型不匹配");
            }
            int aggregateFieldValue = ((IntField) aggregateField).getValue();
            // 更新分组聚合结果
            if (sumGroupResults.containsKey(groupField)) {
                Integer currentSum = sumGroupResults.get(groupField);
                sumGroupResults.put(groupField, currentSum + aggregateFieldValue);
            } else {
                sumGroupResults.put(groupField, aggregateFieldValue);
            }
        }
    }

    /**
     * 将新元组合并到指定分组值的聚合结果中，进行平均值聚合。
     *
     * @param tup
     */
    private void mergeTupleIntoGroupToAggregateAvg(Tuple tup) {
        // 处理无分组情况
        if (groupField == NO_GROUPING) {
            Field field = tup.getField(aggregateField);
            if (field.getType() != Type.INT_TYPE) {
                throw new IllegalArgumentException("该tuple的指定列不是Type.INT_TYPE类型");
            }
            int fieldValue = ((IntField) field).getValue();
            avgResult.sum += fieldValue;
            avgResult.count++;
        } else {
            // 处理有分组情况
            if (avgGroupResults == null) {
                avgGroupResults = new HashMap<>();
            }
            // 获取当前元组的分组字段
            Field groupField = tup.getField(this.groupField);
            if (groupField.getType() != groupFieldType) {
                throw new IllegalArgumentException("该tuple的分组字段类型不匹配");
            }
            // 获取当前元组的聚合字段
            Field aggregateField = tup.getField(this.aggregateField);
            if (aggregateField.getType() != Type.INT_TYPE) {
                throw new IllegalArgumentException("该tuple的聚合字段类型不匹配");
            }
            int aggregateFieldValue = ((IntField) aggregateField).getValue();
            // 更新分组聚合结果
            if (avgGroupResults.containsKey(groupField)) {
                SumCountPair currentAvgResult = avgGroupResults.get(groupField);
                currentAvgResult.sum += aggregateFieldValue;
                currentAvgResult.count++;
                // TODO:因为SumCountPair是可变类型，所以这里不需要放入map
//                avgGroupResults.put(groupField, currentAvgResult);
            } else {
                SumCountPair currentAvgResult = new SumCountPair();
                currentAvgResult.sum = aggregateFieldValue;
                currentAvgResult.count = 1;
                avgGroupResults.put(groupField, currentAvgResult);
            }
        }
    }

    /**
     * 将新元组合并到指定分组值的聚合结果中，进行计数聚合。
     *
     * @param tup
     */
    private void mergeTupleIntoGroupToAggregateCount(Tuple tup) {
        // 处理无分组情况
        if (groupField == NO_GROUPING) {
            Field field = tup.getField(aggregateField);
            if (field.getType() != Type.INT_TYPE) {
                throw new IllegalArgumentException("该tuple的指定列不是Type.INT_TYPE类型");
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
            if (aggregateField.getType() != Type.INT_TYPE) {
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
        switch (op) {
            case MIN:
                // 处理最小值聚合
                return iteratorForAggregateMin();
            case MAX:
                // 处理最大值聚合
                return iteratorForAggregateMax();
            case SUM:
                // 处理求和聚合
                return iteratorForAggregateSum();
            case AVG:
                // 处理平均值聚合
                return iteratorForAggregateAvg();
            case COUNT:
                // 处理计数聚合
                return iteratorForAggregateCount();
            case SC_AVG:
                // 处理分布式平均值聚合
                throw new UnsupportedOperationException("Unsupported aggregation operation: " + op);
            case SUM_COUNT:
                // 处理同时计算总和与计数的聚合
                throw new UnsupportedOperationException("Unsupported aggregation operation: " + op);
            default:
                throw new UnsupportedOperationException("Unsupported aggregation operation: " + op);
        }
    }

    /**
     * 创建遍历最小值聚合结果的操作迭代器。
     *
     * @return
     */
    private OpIterator iteratorForAggregateMin() {
        // 处理无分组情况
        if (groupField == NO_GROUPING) {
            TupleDesc tupleDesc = new TupleDesc(new Type[]{Type.INT_TYPE}, new String[]{"min"});
            Tuple tuple = new Tuple(tupleDesc);
            tuple.setField(0, new IntField(minResult));
            return new TupleIterator(tupleDesc, Arrays.asList(tuple));
        } else {
            // 处理有分组情况
            TupleDesc tupleDesc = new TupleDesc(new Type[]{groupFieldType, Type.INT_TYPE}, new String[]{"groupValue", "min"});
            ArrayList<Tuple> tuples = new ArrayList<>();
            for (Map.Entry<Field, Integer> entry : minGroupResults.entrySet()) {
                Field groupValue = entry.getKey();
                Integer minValue = entry.getValue();
                Tuple tuple = new Tuple(tupleDesc);
                tuple.setField(0, groupValue);
                tuple.setField(1, new IntField(minValue));
                tuples.add(tuple);
            }
            return new TupleIterator(tupleDesc, tuples);
        }
    }

    /**
     * 创建遍历最大值聚合结果的操作迭代器。
     *
     * @return
     */
    private OpIterator iteratorForAggregateMax() {
        // 处理无分组情况
        if (groupField == NO_GROUPING) {
            TupleDesc tupleDesc = new TupleDesc(new Type[]{Type.INT_TYPE}, new String[]{"max"});
            Tuple tuple = new Tuple(tupleDesc);
            tuple.setField(0, new IntField(maxResult));
            return new TupleIterator(tupleDesc, Arrays.asList(tuple));
        } else {
            // 处理有分组情况
            TupleDesc tupleDesc = new TupleDesc(new Type[]{groupFieldType, Type.INT_TYPE}, new String[]{"groupValue", "max"});
            ArrayList<Tuple> tuples = new ArrayList<>();
            for (Map.Entry<Field, Integer> entry : maxGroupResults.entrySet()) {
                Field groupValue = entry.getKey();
                Integer maxValue = entry.getValue();
                Tuple tuple = new Tuple(tupleDesc);
                tuple.setField(0, groupValue);
                tuple.setField(1, new IntField(maxValue));
                tuples.add(tuple);
            }
            return new TupleIterator(tupleDesc, tuples);
        }
    }

    /**
     * 创建遍历求和聚合结果的操作迭代器。
     *
     * @return
     */
    private OpIterator iteratorForAggregateSum() {
        // 处理无分组情况
        if (groupField == NO_GROUPING) {
            TupleDesc tupleDesc = new TupleDesc(new Type[]{Type.INT_TYPE}, new String[]{"sum"});
            Tuple tuple = new Tuple(tupleDesc);
            tuple.setField(0, new IntField(sumResult));
            return new TupleIterator(tupleDesc, Arrays.asList(tuple));
        } else {
            // 处理有分组情况
            TupleDesc tupleDesc = new TupleDesc(new Type[]{groupFieldType, Type.INT_TYPE}, new String[]{"groupValue", "sum"});
            ArrayList<Tuple> tuples = new ArrayList<>();
            for (Map.Entry<Field, Integer> entry : sumGroupResults.entrySet()) {
                Field groupValue = entry.getKey();
                Integer sumValue = entry.getValue();
                Tuple tuple = new Tuple(tupleDesc);
                tuple.setField(0, groupValue);
                tuple.setField(1, new IntField(sumValue));
                tuples.add(tuple);
            }
            return new TupleIterator(tupleDesc, tuples);
        }
    }

    /**
     * 创建遍历平均值聚合结果的操作迭代器。
     *
     * @return
     */
    private OpIterator iteratorForAggregateAvg() {
        // 处理无分组情况
        if (groupField == NO_GROUPING) {
            TupleDesc tupleDesc = new TupleDesc(new Type[]{Type.INT_TYPE}, new String[]{"avg"});
            Tuple tuple = new Tuple(tupleDesc);
            tuple.setField(0, new IntField((int) (1.0 * avgResult.sum / avgResult.count)));
            return new TupleIterator(tupleDesc, Arrays.asList(tuple));
        } else {
            // 处理有分组情况
            TupleDesc tupleDesc = new TupleDesc(new Type[]{groupFieldType, Type.INT_TYPE}, new String[]{"groupValue", "avg"});
            ArrayList<Tuple> tuples = new ArrayList<>();
            for (Map.Entry<Field, SumCountPair> entry : avgGroupResults.entrySet()) {
                Field groupValue = entry.getKey();
                SumCountPair avgResultValue = entry.getValue();
                Tuple tuple = new Tuple(tupleDesc);
                tuple.setField(0, groupValue);
                tuple.setField(1, new IntField((int) (1.0 * avgResultValue.sum / avgResultValue.count)));
                tuples.add(tuple);
            }
            return new TupleIterator(tupleDesc, tuples);
        }
    }

    /**
     * 创建遍历计数聚合结果的操作迭代器。
     *
     * @return
     */
    private OpIterator iteratorForAggregateCount() {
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
