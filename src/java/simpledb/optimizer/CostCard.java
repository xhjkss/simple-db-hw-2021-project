package simpledb.optimizer;

import simpledb.optimizer.JoinOptimizer;
import simpledb.optimizer.LogicalJoinNode;

import java.util.List;

/**
 * 由{@link JoinOptimizer#computeCostAndCardOfSubplan}返回的类，用于指定由plan表示的最优计划的成本和基数。
 */
public class CostCard {
    /**
     * 最优子计划的成本
     */
    public double cost;
    /**
     * 最优子计划的基数
     */
    public int card;
    /**
     * 最优子计划
     */
    public List<LogicalJoinNode> plan;
}
