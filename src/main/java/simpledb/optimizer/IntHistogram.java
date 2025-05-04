package simpledb.optimizer;

import simpledb.execution.Predicate;

/**
 * 一个用于表示基于单个整数字段的固定宽度直方图的类。
 */
public class IntHistogram {
    /**
     * 直方图划分的桶的数量
     */
    private int buckets;
    /**
     * 直方图统计范围下限
     */
    private int min;
    /**
     * 直方图统计范围上限
     */
    private int max;
    /**
     * TODO:
     *  每个桶的宽度，每个桶的统计范围不相同，但宽度相同。
     *  若桶索引为i，则第i个桶的统计范围为：[min + i * width, min + (i + 1) * width)。
     *  桶的统计范围是左闭右开，即包含左端点，不包含右端点，这会导致最大值无法被包含，我们默认最大值在最后一个桶中。
     */
    private int width;
    /**
     * 直方图中每个桶的高度
     */
    private int[] heights;
    /**
     * 直方图中的元素数量
     */
    private int tupleCount;

    /**
     * 创建一个新的 IntHistogram（整数直方图）
     * <p>
     * 该 IntHistogram 应维护一个基于接收到的整数值的直方图。
     * 直方图将被分割成 "buckets" 个桶（区间）。
     * <p>
     * 需要进行直方图统计的数值将通过 "addValue()" 方法逐个提供。
     * <p>
     * 你的实现应在空间和时间复杂度上均与统计的数值数量无关（即 O(1)）。
     * * 例如，不应简单地将所有值存储在排序列表中。
     *
     * @param buckets 直方图划分的桶的数量
     * @param min     该类可能接收的最小整数值（直方图统计范围下限）
     * @param max     该类可能接收的最大整数值（直方图统计范围上限）
     */
    public IntHistogram(int buckets, int min, int max) {
        this.buckets = buckets;
        this.min = min;
        this.max = max;
        this.width = (int) Math.ceil((double) (max - min + 1) / buckets);
        this.heights = new int[buckets];
        for (int i = 0; i < buckets; i++) {
            this.heights[i] = 0;
        }
        this.tupleCount = 0;
    }

    /**
     * 向直方图统计的数据集中添加一个值。
     *
     * @param v 要添加到直方图中的值
     */
    public void addValue(int v) {
        int bucketIndex = valueToBucketIndex(v);
        heights[bucketIndex]++;
        tupleCount++;
    }

    /**
     * 将值转换为桶索引
     *
     * @param v
     * @return
     */
    private int valueToBucketIndex(int v) {
        if (v < min || v > max) {
            throw new IllegalArgumentException("Value out of range");
        }
        // TODO:特判最大值，因为桶的统计范围为左闭右开，即包含左端点，不包含右端点
        if (v == max) {
            return buckets - 1;
        } else {
            return (v - min) / width;
        }
    }

    /**
     * 预估该表上特定谓词（predicate）和操作数的选择性（selectivity）。
     * <p>
     * 例如， 若 "op" 为 "GREATER_THAN" 且 "v" 为 5,
     * 则返回表中值大于 5 的元素比例的预估结果。
     * <p>
     * TODO:selectivity的定义：predicate应用在table后的结果集的tuple数量占原table的tuple数量的比例
     *
     * @param op 运算符
     * @param v  值
     * @return 当前运算符和数值组合的预估选择性（比例值）
     */
    public double estimateSelectivity(Predicate.Op op, int v) {
        /**
         * TODO:计算比例的时候需要除以width，目前不是很清楚这样做的原因，但是文档里面的计算公式都除以了width
         */
        switch (op) {
            case EQUALS:
                if (v < min || v > max) {
                    return 0.0;
                } else {
                    // 计算出对应桶信息
                    int bucketIndex = valueToBucketIndex(v);
                    int height = heights[bucketIndex];
                    // 将这个桶的统计范围全当作数值v，因为这里没有涉及通过v来计算一个大致范围
                    return (double) height / width / tupleCount;
                }
            case GREATER_THAN:
                if (v < min) {
                    // TODO:因为所有桶的元组都 >= min，且 v < min，则所有桶的元组大于 v，则对应比例为1
                    return 1.0;
                } else if (v >= max) {
                    // TODO:因为所有桶的元组都 <= max，且 v >= max，则所有桶的元组都不能满足 > v，则对应比例为0
                    return 0.0;
                } else {
                    // 计算出对应桶信息
                    int bucketIndex = valueToBucketIndex(v);
                    int height = heights[bucketIndex];
                    // 计算出桶的统计范围，左闭右开
                    int right = min + (bucketIndex + 1) * width - 1;
                    // 计算统计范围(v, right]对应的比例
                    double fraction = (double) height * (right - v) / width / tupleCount;
                    // 计算当前桶右侧的所有桶的比例
                    double totalHeight = 0.0;
                    for (int i = bucketIndex + 1; i < buckets; i++) {
                        totalHeight += heights[i];
                    }
                    return fraction + totalHeight / width / tupleCount;
                }
            case GREATER_THAN_OR_EQ:
                if (v < min) {
                    // TODO:因为所有桶的元组都 >= min，且 v < min，则所有桶的元组大于 v，则对应比例为1
                    return 1.0;
                } else if (v > max) {
                    // TODO:因为所有桶的元组都 <= max，且 v > max，则所有桶的元组都不能满足 >= v，则对应比例为0
                    return 0.0;
                } else {
                    // 计算出对应桶信息
                    int bucketIndex = valueToBucketIndex(v);
                    int height = heights[bucketIndex];
                    // 计算出桶的统计范围，左闭右开
                    int right = min + (bucketIndex + 1) * width - 1;
                    // 计算统计范围[v, right]对应的比例，TODO:这里的统计范围是闭区间，需要在计算宽度比例的时候加1，即right - v + 1
                    double fraction = (double) height * (right - v + 1) / width / tupleCount;
                    // 计算当前桶右侧的所有桶的比例
                    double totalHeight = 0.0;
                    for (int i = bucketIndex + 1; i < buckets; i++) {
                        totalHeight += heights[i];
                    }
                    return fraction + totalHeight / width / tupleCount;
                }
            case LESS_THAN:
                if (v <= min) {
                    // TODO:因为所有桶的元组都 >= min，且 v <= min，则所有桶的元组 >= v，则所有桶的元组都不能满足 < v，则对应比例为0
                    return 0.0;
                } else if (v > max) {
                    // TODO:因为所有桶的元组都 <= max，且 v > max，则所有桶的元组都不 < v，则对应比例为1
                    return 1.0;
                } else {
                    // 计算出对应桶信息
                    int bucketIndex = valueToBucketIndex(v);
                    int height = heights[bucketIndex];
                    // 计算出桶的统计范围，左闭右开
                    int left = min + bucketIndex * width;
                    // 计算统计范围[left, v)对应的比例
                    double fraction = (double) height * (v - left) / width / tupleCount;
                    // 计算当前桶左侧的所有桶的比例
                    double totalHeight = 0.0;
                    for (int i = 0; i < bucketIndex; i++) {
                        totalHeight += heights[i];
                    }
                    return fraction + totalHeight / width / tupleCount;
                }
            case LESS_THAN_OR_EQ:
                if (v < min) {
                    // TODO:因为所有桶的元组都 >= min，且 v < min，则所有桶的元组 > v，则所有桶的元组都不能满足 < v，则对应比例为0
                    return 0.0;
                } else if (v > max) {
                    // TODO:因为所有桶的元组都 <= max，且 v > max，则所有桶的元组都不 < v，则对应比例为1
                    return 1.0;
                } else {
                    // 计算出对应桶信息
                    int bucketIndex = valueToBucketIndex(v);
                    int height = heights[bucketIndex];
                    // 计算出桶的统计范围，左闭右开
                    int left = min + bucketIndex * width;
                    // 计算统计范围[left, v]对应的比例，TODO:这里的统计范围是闭区间，需要在计算宽度比例的时候加1，即v - left + 1
                    double fraction = (double) height * (v - left + 1) / width / tupleCount;
                    // 计算当前桶左侧的所有桶的比例
                    double totalHeight = 0.0;
                    for (int i = 0; i < bucketIndex; i++) {
                        totalHeight += heights[i];
                    }
                    return fraction + totalHeight / width / tupleCount;
                }
            case NOT_EQUALS:
                // 通过取反来计算不等于的选择性
                return 1 - estimateSelectivity(Predicate.Op.EQUALS, v);
            default:
                throw new UnsupportedOperationException("Unsupported operation: " + op);
        }
    }

    /**
     * @return 此直方图的平均选择性（average selectivity）
     * <p>
     * 注意：实现基本的连接（join）优化并不强制要求此方法，
     * 但若需实现更高效的优化策略，则可能需要此方法。
     */
    public double avgSelectivity() {
        // some code goes here
        return 1.0;
    }

    /**
     * @return 用于调试的直方图描述字符串
     */
    public String toString() {
        // some code goes here
        return null;
    }
}
