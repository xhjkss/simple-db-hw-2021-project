package simpledb.optimizer;

import simpledb.common.Database;
import simpledb.common.Type;
import simpledb.execution.Predicate;
import simpledb.execution.SeqScan;
import simpledb.storage.*;
import simpledb.transaction.Transaction;
import simpledb.transaction.TransactionId;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * TableStats 存储查询中基表的统计信息（如直方图）
 * 注意：在lab1和lab2中无需实现此类
 */
public class TableStats {

    private static final ConcurrentMap<String, TableStats> statsMap = new ConcurrentHashMap<>();

    static final int IOCOSTPERPAGE = 1000;

    public static TableStats getTableStats(String tablename) {
        return statsMap.get(tablename);
    }

    public static void setTableStats(String tablename, TableStats stats) {
        statsMap.put(tablename, stats);
    }

    public static void setStatsMap(Map<String, TableStats> s) {
        try {
            java.lang.reflect.Field statsMapF = TableStats.class.getDeclaredField("statsMap");
            statsMapF.setAccessible(true);
            statsMapF.set(null, s);
        } catch (NoSuchFieldException | IllegalAccessException | IllegalArgumentException | SecurityException e) {
            e.printStackTrace();
        }

    }

    public static Map<String, TableStats> getStatsMap() {
        return statsMap;
    }

    public static void computeStatistics() {
        Iterator<Integer> tableIt = Database.getCatalog().tableIdIterator();

        System.out.println("Computing table stats.");
        while (tableIt.hasNext()) {
            int tableid = tableIt.next();
            TableStats s = new TableStats(tableid, IOCOSTPERPAGE);
            setTableStats(Database.getCatalog().getTableName(tableid), s);
        }
        System.out.println("Done.");
    }

    /**
     * 直方图的分箱数量。
     * 可根据需要增加该值至100以上，但测试代码假定直方图至少包含100个分箱。
     */
    static final int NUM_HIST_BINS = 100;

    /**
     * 每页IO成本
     */
    private int ioCostPerPage;
    /**
     * 表对应存储文件
     */
    private DbFile dbFile;
    /**
     * 表对应元组描述符
     */
    private TupleDesc tupleDesc;
    /**
     * 表各个字段对应最小最大值对，如果对应字段不是 {@link Type#INT_TYPE} 类型，则为null
     */
    private MinMaxPair[] minMaxPairAr;
    /**
     * 表各个字段对应的直方图统计对象，目前只支持 {@link Type#INT_TYPE} 类型和 {@link Type#STRING_TYPE} 类型
     */
    private Object[] histogramAr;
    /**
     * 表元组总数
     */
    private Integer tupleCount = 0;


    /**
     * 创建新的TableStats对象，用于跟踪数据表中各列的统计信息
     *
     * @param tableid       需要计算统计信息的数据表ID
     * @param ioCostPerPage 每页IO成本（不区分顺序扫描IO和磁盘寻道操作）
     */
    public TableStats(int tableid, int ioCostPerPage) {
        /**
         * 本函数需要执行以下操作：
         * 获取目标表的DbFile对象
         * 扫描所有元组并计算所需统计值
         *
         * 实现要求：
         * 需保持合理的执行效率
         * 允许但不强制要求单次表扫描完成
         */
        this.ioCostPerPage = ioCostPerPage;
        this.dbFile = Database.getCatalog().getDatabaseFile(tableid);
        this.tupleDesc = Database.getCatalog().getTupleDesc(tableid);
        this.minMaxPairAr = new MinMaxPair[tupleDesc.numFields()];
        this.histogramAr = new Object[tupleDesc.numFields()];
        init();
    }

    /**
     * 初始化表相关状态信息，比如各个字段的最小最大值对，以及初始化各个字段对应的直方图
     */
    private void init() {
        TransactionId transactionId = new TransactionId();
        DbFileIterator iterator = dbFile.iterator(transactionId);
        try {
            // 获取字段数量
            int numFields = tupleDesc.numFields();
            // 初始化最小最大值对
            for (int i = 0; i < numFields; i++) {
                Type fieldType = tupleDesc.getFieldType(i);
                switch (fieldType) {
                    case INT_TYPE:
                        minMaxPairAr[i] = new MinMaxPair();
                        continue;
                    case STRING_TYPE:
                        continue;
                    default:
                        throw new UnsupportedOperationException("不支持类型为" + fieldType + "的字段");
                }
            }
            // 第一次遍历整张表，收集相关信息，比如最小最大值等
            iterator.open();
            while (iterator.hasNext()) {
                Tuple tuple = iterator.next();
                tupleCount++;
                for (int i = 0; i < numFields; i++) {
                    Type fieldType = tupleDesc.getFieldType(i);
                    Field field = tuple.getField(i);
                    switch (fieldType) {
                        case INT_TYPE:
                            // 转化为整数字段类型
                            IntField intField = (IntField) field;
                            // 更新最小最大值对
                            minMaxPairAr[i].min = Math.min(minMaxPairAr[i].min, intField.getValue());
                            minMaxPairAr[i].max = Math.max(minMaxPairAr[i].max, intField.getValue());
                            continue;
                        case STRING_TYPE:
                            // 不处理STRING_TYPE的字段
                            continue;
                        default:
                            throw new UnsupportedOperationException("不支持类型为" + fieldType + "的字段");
                    }
                }
            }
            // 初始化直方图
            for (int i = 0; i < numFields; i++) {
                Type fieldType = tupleDesc.getFieldType(i);
                switch (fieldType) {
                    case INT_TYPE:
                        histogramAr[i] = new IntHistogram(NUM_HIST_BINS, minMaxPairAr[i].min, minMaxPairAr[i].max);
                        continue;
                    case STRING_TYPE:
                        histogramAr[i] = new StringHistogram(NUM_HIST_BINS);
                        continue;
                    default:
                        throw new UnsupportedOperationException("不支持类型为" + fieldType + "的字段");
                }
            }
            // 第二次遍历整张表，将对应字段的值添加到直方图中
            iterator.rewind();
            while (iterator.hasNext()) {
                Tuple tuple = iterator.next();
                for (int i = 0; i < numFields; i++) {
                    Type fieldType = tupleDesc.getFieldType(i);
                    Field field = tuple.getField(i);
                    switch (fieldType) {
                        case INT_TYPE:
                            // 转化为整数字段类型
                            IntField intField = (IntField) field;
                            // 将字段值添加到直方图中
                            ((IntHistogram) histogramAr[i]).addValue(intField.getValue());
                            continue;
                        case STRING_TYPE:
                            // 转化为字符串字段类型
                            StringField stringField = (StringField) field;
                            // 将字段值添加到直方图中
                            ((StringHistogram) histogramAr[i]).addValue(stringField.getValue());
                            continue;
                        default:
                            throw new UnsupportedOperationException("不支持类型为" + fieldType + "的字段");
                    }
                }
            }
        } catch (Exception e) {
            throw new RuntimeException("TableStatus初始化失败");
        }
    }

    /**
     * 估算顺序扫描文件的成本（假设读取每页的成本为costPerPageIO）。
     * 可假定不存在磁盘寻道操作且缓冲池中无缓存页。
     * <p>
     * 同时假设硬盘每次只能读取完整页，因此：
     * 若表最后一页只包含一个元组，其读取成本与完整页相同
     * （实际硬盘通常无法高效处理小于页面的寻址）
     *
     * @return 表扫描的预估成本
     */
    public double estimateScanCost() {
        return ((HeapFile) dbFile).numPages() * ioCostPerPage;
    }

    /**
     * 计算应用指定选择度谓词后，关系中的预估元组数量
     *
     * @param selectivityFactor 作用于该表上的谓词选择度（取值范围0.0-1.0）
     * @return 应用指定选择度后的预估扫描基数
     */
    public int estimateTableCardinality(double selectivityFactor) {
        return (int) Math.ceil(tupleCount * selectivityFactor);
    }

    /**
     * 返回指定字段在给定操作符下的平均选择度
     *
     * @param field 字段索引（从0开始计数）
     * @param op    谓词中的比较操作符（如=、>、<等）
     *              方法语义说明：对于给定数据表，在未知字段具体值的情况下，
     *              返回该字段的预期选择度。该值可从直方图数据估算得出。
     */
    public double avgSelectivity(int field, Predicate.Op op) {
        // some code goes here
        return 1.0;
    }

    /**
     * 估算形如 <tt>field op constant</tt> 谓词的选择度
     *
     * @param field    谓词作用的字段索引
     * @param op       谓词中的逻辑运算符（如=、>、<等）
     * @param constant 字段比较的常量值
     * @return 预估的选择度（满足条件的元组比例）
     */
    public double estimateSelectivity(int field, Predicate.Op op, Field constant) {
        // 获取字段类型
        Type fieldType = tupleDesc.getFieldType(field);
        switch (fieldType) {
            case INT_TYPE:
                // 将字段值转为整数字段类型
                IntField intField = (IntField) constant;
                return ((IntHistogram) histogramAr[field]).estimateSelectivity(op, intField.getValue());
            case STRING_TYPE:
                // 将字段值转为字符串字段类型
                StringField stringField = (StringField) constant;
                return ((StringHistogram) histogramAr[field]).estimateSelectivity(op, stringField.getValue());
            default:
                throw new UnsupportedOperationException("不支持类型为" + fieldType + "的字段");
        }
    }

    /**
     * 返回当前数据表中的总元组数
     */
    public int totalTuples() {
        return tupleCount;
    }

    /**
     * 表字段类型为 {@link Type#INT_TYPE} 对应直方图所需的最小最大值对
     */
    private class MinMaxPair {
        Integer min;
        Integer max;

        private MinMaxPair() {
            this.min = Integer.MAX_VALUE;
            this.max = Integer.MIN_VALUE;
        }

        private MinMaxPair(Integer min, Integer max) {
            this.min = min;
            this.max = max;
        }
    }
}
