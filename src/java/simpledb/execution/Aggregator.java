package simpledb.execution;

import simpledb.storage.Tuple;
import simpledb.storage.TupleIterator;

import java.io.Serializable;

/**
 * 用于计算元组列表聚合值的通用接口
 */
public interface Aggregator extends Serializable {
    int NO_GROUPING = -1;

    /**
     * todo:SUM_COUNT 和 SC_AVG 仅在 lab7 中使用，在此之前无需实现它们
     */
    enum Op implements Serializable {
        MIN, MAX, SUM, AVG, COUNT,
        /**
         * todo:SUM_COUNT：同时计算总和与计数，将在 lab7 中用于计算分布式平均值。
         */
        SUM_COUNT,
        /**
         * todo:SC_AVG：计算一组SUM_COUNT元组的平均值，将在 lab7 中用于计算分布式平均值。
         */
        SC_AVG;

        /**
         * 通过包含整型索引的字符串访问操作的接口（为命令行操作提供便利）
         *
         * @param s 包含有效操作索引整数的字符串
         * @return
         */
        public static Op getOp(String s) {
            return getOp(Integer.parseInt(s));
        }

        /**
         * 通过整数值访问操作的接口（便于命令行使用）
         *
         * @param i 有效的操作索引整数值
         */
        public static Op getOp(int i) {
            return values()[i];
        }

        public String toString() {
            if (this == MIN)
                return "min";
            if (this == MAX)
                return "max";
            if (this == SUM)
                return "sum";
            if (this == SUM_COUNT)
                return "sum_count";
            if (this == AVG)
                return "avg";
            if (this == COUNT)
                return "count";
            if (this == SC_AVG)
                return "sc_avg";
            throw new IllegalStateException("impossible to reach here");
        }
    }

    /**
     * 将新元组合并到指定分组值的聚合结果中，若该分组值尚未存在，则创建新的分组聚合结果。
     *
     * @param tup 包含聚合字段和分组字段的元组
     */
    void mergeTupleIntoGroup(Tuple tup);

    /**
     * 创建一个遍历分组聚合结果的操作迭代器
     *
     * @see TupleIterator 可参考的辅助迭代器
     */
    OpIterator iterator();

}
