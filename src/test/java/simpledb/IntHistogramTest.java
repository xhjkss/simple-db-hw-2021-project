package simpledb;

import org.junit.Test;
import org.junit.Assert;

import simpledb.execution.Predicate.Op;
import simpledb.optimizer.IntHistogram;

public class IntHistogramTest {

    /**
     * 测试以确认IntHistogram实现为常量空间复杂度
     * （或至少是合理的小空间；若常数项较优，O(log(n))复杂度可能也可接受）
     */
    @Test
    public void orderOfGrowthTest() {
		// 本测试无需设置超时限制
		// 打印调试语句所耗时间 >> 某些低效算法的执行时间
        IntHistogram h = new IntHistogram(10000, 0, 100);

		// 向直方图输入超过我们128MB堆内存容量（4字节整型）的数据量
		// 如果测试失败，说明有人在存储所有输入值...
        for (int c = 0; c < 33554432; c++) {
            h.addValue((c * 23) % 101);    // Pseudo-random number; at least get a distribution
        }

		// 尝试输出所有值，确保"estimateSelectivity()"
		// 不会引发任何问题
        double selectivity = 0.0;
        for (int c = 0; c < 101; c++) {
            selectivity += h.estimateSelectivity(Op.EQUALS, c);
        }

		/**
		 * 根据定义，所有选择度的总和应为1。
		 * 但需为舍入误差预留足够裕度
		 * （Java的double类型可保证约15位有效数字精度）
		 */
		Assert.assertTrue(selectivity > 0.99);
    }

    /**
     * 测试最小值和最大值均为负数的情况。
     */
    @Test
    public void negativeRangeTest() {
        IntHistogram h = new IntHistogram(10, -60, -10);

		// 所有数值均为负数
		// 且数据量超过分箱(bin)数量
        for (int c = -60; c <= -10; c++) {
            h.addValue(c);
            h.estimateSelectivity(Op.EQUALS, c);
        }

		// 即使仅使用10个分箱(bins)和50个数值，
		// 该特定值的选择度(selectivity)也不应超过0.2
        Assert.assertTrue(h.estimateSelectivity(Op.EQUALS, -33) < 0.3);

		// 而且选择度确实不应为0
		// 不过考虑到实际等于-33的元素占比为0.02，
		// 该值很可能低至0.02
        Assert.assertTrue(h.estimateSelectivity(Op.EQUALS, -33) > 0.001);
    }

    /**
     * 需确保等值分箱处理逻辑合理有效
     */
    @Test
    public void opEqualsTest() {
        IntHistogram h = new IntHistogram(10, 1, 10);

        // 设置一些值
        h.addValue(3);
        h.addValue(3);
        h.addValue(3);

		// 理论上此处应返回"1.0"；
		// 但考虑到可能的替代实现方案，需采取保守处理
        Assert.assertTrue(h.estimateSelectivity(Op.EQUALS, 3) > 0.8);
        Assert.assertTrue(h.estimateSelectivity(Op.EQUALS, 8) < 0.001);
    }

    /**
     * 需确保大于分箱(GREATER_THAN binning)的处理逻辑合理有效
     */
    @Test
    public void opGreaterThanTest() {
        IntHistogram h = new IntHistogram(10, 1, 10);

        // 设置一些值
        h.addValue(3);
        h.addValue(3);
        h.addValue(3);
        h.addValue(1);
        h.addValue(10);

        // 考虑到可能的替代实现方案，需采取保守处理
        Assert.assertTrue(h.estimateSelectivity(Op.GREATER_THAN, -1) > 0.999);
        Assert.assertTrue(h.estimateSelectivity(Op.GREATER_THAN, 2) > 0.6);
        Assert.assertTrue(h.estimateSelectivity(Op.GREATER_THAN, 4) < 0.4);
        Assert.assertTrue(h.estimateSelectivity(Op.GREATER_THAN, 12) < 0.001);
    }

    /**
     * 需确保小于分箱(LESS_THAN binning)的处理逻辑合理可靠
     */
    @Test
    public void opLessThanTest() {
        IntHistogram h = new IntHistogram(10, 1, 10);

        // 设置一些值
        h.addValue(3);
        h.addValue(3);
        h.addValue(3);
        h.addValue(1);
        h.addValue(10);

        // 考虑到可能的替代实现方案，需采取保守处理
        Assert.assertTrue(h.estimateSelectivity(Op.LESS_THAN, -1) < 0.001);
        Assert.assertTrue(h.estimateSelectivity(Op.LESS_THAN, 2) < 0.4);
        Assert.assertTrue(h.estimateSelectivity(Op.LESS_THAN, 4) > 0.6);
        Assert.assertTrue(h.estimateSelectivity(Op.LESS_THAN, 12) > 0.999);
    }

    /**
	 * 需确保小于分箱大于等于分箱(GREATER_THAN_OR_EQ binning)的处理逻辑合理可靠
     */
    @Test
    public void opGreaterThanOrEqualsTest() {
        IntHistogram h = new IntHistogram(10, 1, 10);

        // 设置一些值
        h.addValue(3);
        h.addValue(3);
        h.addValue(3);
        h.addValue(1);
        h.addValue(10);

        // 考虑到可能的替代实现方案，需采取保守处理
        Assert.assertTrue(h.estimateSelectivity(Op.GREATER_THAN_OR_EQ, -1) > 0.999);
        Assert.assertTrue(h.estimateSelectivity(Op.GREATER_THAN_OR_EQ, 2) > 0.6);
        Assert.assertTrue(h.estimateSelectivity(Op.GREATER_THAN_OR_EQ, 3) > 0.45);
        Assert.assertTrue(h.estimateSelectivity(Op.GREATER_THAN_OR_EQ, 4) < 0.5);
        Assert.assertTrue(h.estimateSelectivity(Op.GREATER_THAN_OR_EQ, 12) < 0.001);
    }

    /**
	 * 需确保小于分箱大于等于分箱(LESS_THAN_OR_EQ binning)的处理逻辑合理可靠
     */
    @Test
    public void opLessThanOrEqualsTest() {
        IntHistogram h = new IntHistogram(10, 1, 10);

        // 设置一些值
        h.addValue(3);
        h.addValue(3);
        h.addValue(3);
        h.addValue(1);
        h.addValue(10);

        // 考虑到可能的替代实现方案，需采取保守处理
        Assert.assertTrue(h.estimateSelectivity(Op.LESS_THAN_OR_EQ, -1) < 0.001);
        Assert.assertTrue(h.estimateSelectivity(Op.LESS_THAN_OR_EQ, 2) < 0.4);
        Assert.assertTrue(h.estimateSelectivity(Op.LESS_THAN_OR_EQ, 3) > 0.45);
        Assert.assertTrue(h.estimateSelectivity(Op.LESS_THAN_OR_EQ, 4) > 0.6);
        Assert.assertTrue(h.estimateSelectivity(Op.LESS_THAN_OR_EQ, 12) > 0.999);
    }

    /**
	 * 需确保小于分箱大于等于分箱(equality binning)的处理逻辑合理可靠
     */
    @Test
    public void opNotEqualsTest() {
        IntHistogram h = new IntHistogram(10, 1, 10);

        // 设置一些值
        h.addValue(3);
        h.addValue(3);
        h.addValue(3);

        // 考虑到可能的替代实现方案，需采取保守处理
        Assert.assertTrue(h.estimateSelectivity(Op.NOT_EQUALS, 3) < 0.001);
        Assert.assertTrue(h.estimateSelectivity(Op.NOT_EQUALS, 8) > 0.01);
    }
}
