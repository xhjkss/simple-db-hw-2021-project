package simpledb.execution;

import simpledb.optimizer.LogicalJoinNode;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * PlanCache是一个辅助类，可用于存储对给定连接集合进行排序的最佳方式
 */
public class PlanCache {
    /**
     * 存储连接集合的最佳顺序
     */
    final Map<Set<LogicalJoinNode>, List<LogicalJoinNode>> bestOrders = new HashMap<>();
    /**
     * 存储连接集合的最佳成本
     */
    final Map<Set<LogicalJoinNode>, Double> bestCosts = new HashMap<>();
    /**
     * 存储连接集合的最佳基数
     */
    final Map<Set<LogicalJoinNode>, Integer> bestCardinalities = new HashMap<>();

    /**
     * 为特定的连接集合添加新的成本、基数和排序。
     * 不验证新成本是否小于之前添加的成本-- 仅简单地为指定的连接集合添加或替换现有计划
     *
     * @param s     正在添加新排序（计划）的连接集合
     * @param cost  指定计划的估计成本
     * @param card  指定计划的估计基数
     * @param order 计划中连接的排序
     */
    public void addPlan(Set<LogicalJoinNode> s, double cost, int card, List<LogicalJoinNode> order) {
        bestOrders.put(s, order);
        bestCosts.put(s, cost);
        bestCardinalities.put(s, card);
    }

    /**
     * 在缓存中查找指定计划的最佳连接顺序
     *
     * @param s 要查找最佳顺序的连接集合
     * @return 缓存中s的最佳顺序
     */
    public List<LogicalJoinNode> getOrder(Set<LogicalJoinNode> s) {
        return bestOrders.get(s);
    }

    /**
     * 在缓存中查找指定计划的最佳成本
     *
     * @param s 要查找最佳成本的连接集合
     * @return 缓存中s的最佳成本
     */
    public double getCost(Set<LogicalJoinNode> s) {
        return bestCosts.get(s);
    }

    /**
     * 在缓存中查找指定计划的最佳基数
     *
     * @param s 要查找最佳基数的连接集合
     * @return 缓存中s的最佳基数
     */
    public int getCard(Set<LogicalJoinNode> s) {
        return bestCardinalities.get(s);
    }
}
