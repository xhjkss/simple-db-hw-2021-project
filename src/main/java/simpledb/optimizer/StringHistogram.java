package simpledb.optimizer;

import simpledb.execution.Predicate;

/**
 * 基于字符串类型字段的固定宽度直方图实现类。
 */
public class StringHistogram {
    final IntHistogram hist;

    /**
     * 创建一个具有指定桶数的字符串直方图(StringHistogram)。
     * <p>
     * 本实现通过将每个字符串转换为整数，基于IntHistogram来实现。
     *
     * @param buckets 要划分的桶数量
     */
    public StringHistogram(int buckets) {
        hist = new IntHistogram(buckets, minVal(), maxVal());
    }

    /**
     * 将字符串转换为整数，并保证以下性质：
     * 若返回值return value(s1) < 返回值return value(s2), 则 s1 < s2
     */
    private int stringToInt(String s) {
        int i;
        int v = 0;
        for (i = 3; i >= 0; i--) {
            if (s.length() > 3 - i) {
                int ci = s.charAt(3 - i);
                v += (ci) << (i * 8);
            }
        }

        // 临时解决方案 - 规避字符串值超出[min,max]范围导致的错误结果
        if (!(s.equals("") || s.equals("zzzz"))) {
            if (v < minVal()) {
                v = minVal();
            }

            if (v > maxVal()) {
                v = maxVal();
            }
        }

        return v;
    }

    /**
     * @return 直方图统计范围内的最大值
     */
    int maxVal() {
        return stringToInt("zzzz");
    }

    /**
     * @return 直方图统计范围内的最小值
     */
    int minVal() {
        return stringToInt("");
    }

    /**
     * 向直方图中添加新值
     */
    public void addValue(String s) {
        int val = stringToInt(s);
        hist.addValue(val);
    }

    /**
     * 预估指定字符串谓词的选择性（返回0到1之间的double值）
     *
     * @param op 要应用的比较操作符
     * @param s  要应用操作符的字符串
     */
    public double estimateSelectivity(Predicate.Op op, String s) {
        int val = stringToInt(s);
        return hist.estimateSelectivity(op, val);
    }

    /**
     * @return 本直方图的平均选择性
     * <p>
     * 注意：实现基础的连接(join)优化并不强制要求此方法，
     * 但在需要实现更高效率的优化方案时可能需要使用。
     */
    public double avgSelectivity() {
        return hist.avgSelectivity();
    }
}
