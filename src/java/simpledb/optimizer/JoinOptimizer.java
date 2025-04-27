package simpledb.optimizer;

import simpledb.common.Database;
import simpledb.ParsingException;
import simpledb.execution.*;
import simpledb.storage.TupleDesc;

import java.util.*;

import javax.swing.*;
import javax.swing.tree.*;

import static simpledb.execution.Join.DEFAULT_BLOCK_CACHE_SIZE;

/**
 * JoinOptimizer类负责对一系列连接操作进行最优排序，并为给定的逻辑计划选择最佳的连接实例化方式。
 * TODO：
 *    Cardinality中文译名为：基数。
 *    1.如果是指一列，那么基数就是不同值的个数。
 *    2.如果是指一个关系，那么就是整个关系的大小也就是行（tuples）的个数。猜测这么定义是因为一般一个表都是有主键的，那么每一行肯定都是不同的。
 *    3.如果是指查询的中间结果，也是指结果集的大小。
 */
public class JoinOptimizer {
    final LogicalPlan p;

    /**
     * 多表连接的操作顺序
     */
    final List<LogicalJoinNode> joins;

    /**
     * 构造函数
     *
     * @param p     正在优化的逻辑计划
     * @param joins 正在执行的连接操作列表
     */
    public JoinOptimizer(LogicalPlan p, List<LogicalJoinNode> joins) {
        this.p = p;
        this.joins = joins;
    }

    /**
     * 返回用于计算给定逻辑连接的最佳迭代器，基于指定的统计信息以及提供的左右子计划。
     * 注意，这里没有足够的信息来确定哪个计划应该是内部/外部计划 -- 因为OpIterator不提供任何基数估计，而且统计信息只包含有关基表的信息。
     * 因此，plan1
     *
     * @param lj    正在考虑的连接操作
     * @param plan1 左连接节点的子节点
     * @param plan2 右连接节点的子节点
     */
    public static OpIterator instantiateJoin(LogicalJoinNode lj, OpIterator plan1, OpIterator plan2) throws ParsingException {
        int t1id = 0, t2id = 0;
        OpIterator j;

        try {
            t1id = plan1.getTupleDesc().fieldNameToIndex(lj.f1QuantifiedName);
        } catch (NoSuchElementException e) {
            throw new ParsingException("Unknown field " + lj.f1QuantifiedName);
        }

        if (lj instanceof LogicalSubplanJoinNode) {
            t2id = 0;
        } else {
            try {
                t2id = plan2.getTupleDesc().fieldNameToIndex(
                        lj.f2QuantifiedName);
            } catch (NoSuchElementException e) {
                throw new ParsingException("Unknown field "
                        + lj.f2QuantifiedName);
            }
        }

        JoinPredicate p = new JoinPredicate(t1id, lj.p, t2id);

        if (lj.p == Predicate.Op.EQUALS) {

            try {
                // dynamically load HashEquiJoin -- if it doesn't exist, just
                // fall back on regular join
                Class<?> c = Class.forName("simpledb.execution.HashEquiJoin");
                java.lang.reflect.Constructor<?> ct = c.getConstructors()[0];
                j = (OpIterator) ct
                        .newInstance(new Object[]{p, plan1, plan2});
            } catch (Exception e) {
                j = new Join(p, plan1, plan2);
            }
        } else {
            j = new Join(p, plan1, plan2);
        }

        return j;

    }

    /**
     * 估算连接操作的成本。
     * TODO:连接成本 = IO成本(即扫描表的成本) + CPU成本(运用谓词计算的成本)
     * <p>
     * 连接操作的成本应该基于你在Lab 2中实现的连接算法来计算。
     * 它应该是一个关于查询过程中必须读取的数据量以及你的连接操作执行的CPU操作次数的函数。
     * 假设单个谓词应用的成本大约为1。
     *
     * @param j     表示正在执行的连接操作的LogicalJoinNode
     * @param card1 查询左侧表的估计基数(TODO:即左侧表的元组数量)
     * @param card2 查询右侧表的估计基数(TODO:即右侧表的元组数量)
     * @param cost1 查询左侧表一次完整扫描的估计成本
     * @param cost2 查询右侧表一次完整扫描的估计成本
     * @return 该查询的估计成本，以cost1和cost2为基准
     */
    public double estimateJoinCost(LogicalJoinNode j, int card1, int card2, double cost1, double cost2) {
        if (j instanceof LogicalSubplanJoinNode) {
            // LogicalSubplanJoinNode代表一个子查询。
            // 你不需要在Lab 3中为这些实现正确的支持。
            return card1 + cost1 + cost2;
        } else {
            // 在这里插入你的代码。
            // 提示：如果你实现了一个比基本嵌套循环连接更复杂的连接算法，你可能需要使用变量"j"。
            double totalCost = 0;
            /**
             * TODO:针对简单循环嵌套连接 {@link Join#simpleNestedLoopJoin()}，估计连接成本
             *      IO成本 = 一次扫描左表的成本(即cost1) + 多次扫描右侧表的成本(对于每个左表元组，都要扫描一次右表，则需要扫描card1次右表，即card1 * cost2)
             *            = cost1 + card1 * cost2
             *      CPU成本 = 左表元组数量(即card1) * 右表元组数量(即card2)
             *             = card1 * card2
             *      总成本 = IO成本 + CPU成本
             *            = cost1 + card1 * cost2 + card1 * card2
             */
            totalCost = cost1 + card1 * cost2 + card1 * cost2;
            /**
             * TODO:针对索引循环嵌套连接(等值连接) {@link Join#indexNestedLoopJoin()}，估计连接成本
             *      IO成本 = 一次扫描左表的成本(即cost1) + 一次扫描右侧表的成本(即cost2)
             *            = cost1 + cost2
             *      CPU成本 = 右表的元组数量(对于右表的一个元组，在左表可能有多个匹配结果，只能计算近似值，使用card2来近似替代)
             *             = card2
             *      总成本 = IO成本 + CPU成本
             *            = cost1 + cost2 + card2
             */
//            totalCost = cost1 + cost2 + card2;
            /**
             * TODO:针对基于缓存的块嵌套循环连接 {@link Join#cacheBasedBlockNestedLoopJoin()}，估计连接成本
             *      IO成本 = 一次扫描左表的成本(即cost1) + 多次扫描右侧表的成本(当左侧表缓存区满的时候，就需要扫描一次右侧表，这需要根据LogicalJoinNode j进行计算，获取左侧表元组大小，然后计算缓冲区长度tupleCacheLength，则需要扫描card1 / tupleCacheLength次右表，即card1 / tupleCacheLength * cost2)
             *            = cost1 + card1 / tupleCacheLength * cost2
             *      CPU成本 = 左表元组数量(即card1) * 右表元组数量(即card2)
             *             = card1 * card2
             *      总成本 = IO成本 + CPU成本
             *            = cost1 + card1 / tupleCacheLength * cost2 + card1 * card2
             *
             * TODO:测试的时侯有问题，因为相关对象并没有存储表别名相关映射信息，导致获取不了表id，所以计算不了{@link Join#cacheBasedBlockNestedLoopJoin()}的连接成本，也不能计算{@link Join#cacheBasedSortMergeJoin()}的连接成本
             */
//            Integer tableId = p.getTableId(j.t1Alias);
//            TupleDesc tupleDesc = Database.getCatalog().getTupleDesc(tableId);
//            int tupleCacheLength = DEFAULT_BLOCK_CACHE_SIZE / tupleDesc.getSize();
//            totalCost = cost1 + card1 / tupleCacheLength * cost2 + card1 * card2;
            return totalCost;
        }
    }

    /**
     * 估算连接的基数。
     * 连接的基数是指连接操作产生的元组数量。
     *
     * @param j      表示正在执行的连接操作的LogicalJoinNode
     * @param card1  连接中左表的基数
     * @param card2  连接中右表的基数
     * @param t1pkey 左表是否是主键表？
     * @param t2pkey 右表是否是主键表？
     * @param stats  表统计信息，通过表名（非别名）引用
     * @return 连接操作的基数
     */
    public int estimateJoinCardinality(LogicalJoinNode j, int card1, int card2, boolean t1pkey, boolean t2pkey, Map<String, TableStats> stats) {
        if (j instanceof LogicalSubplanJoinNode) {
            // LogicalSubplanJoinNode代表一个子查询。
            // 你不需要在Lab 3中为这些实现正确的支持。
            return card1;
        } else {
            return estimateTableJoinCardinality(j.p, j.t1Alias, j.t2Alias,
                    j.f1PureName, j.f2PureName, card1, card2, t1pkey, t2pkey,
                    stats, p.getTableAliasToIdMapping());
        }
    }

    /**
     * 估算两个表的连接基数。
     * <p>
     * TODO:lab3中的文档重要说明如下：
     *      注意上述连接计划p中包含形如joincost((t1 join t2) join t3)的表达式。
     *      要评估这个表达式，你需要某种方法来估算t1 join t2的大小（元组数量）。这个连接基数估算问题比过滤选择度估算问题更难。
     *      在本实验中，你不需要为此做任何复杂的处理，不过在2.4节的可选练习中包含了一个基于直方图的连接选择度估算方法。
     *          1.对于等值连接（equality joins）：
     *              1.1 当其中一个属性是主键时，连接产生的元组数量不能大于非主键属性的基数
     *              1.2 当没有主键时，很难准确说明输出的大小：
     *                  可能是两个表基数的乘积（如果两个表的所有元组都具有相同的值），也可能是0
     *                  使用一个简单的启发式方法是可以的（比如，取两个表中较大的那个表的大小）
     *          2.对于范围扫描（range scans）：
     *              同样很难准确说明大小，输出的大小应该与输入的大小成比例，可以假设笛卡尔积的固定比例会被范围扫描输出（比如30%）
     *              一般来说，范围连接的成本应该大于两个相同大小的表进行非主键相等连接的成本
     *
     * @param joinOp         连接谓词
     * @param table1Alias    第1个表的别名
     * @param table2Alias    第2个表的别名
     * @param field1PureName 第1个表的所用连接字段的真实字段名
     * @param field2PureName 第2个表的所用连接字段的真实字段名
     * @param card1          第1个表的基数
     * @param card2          第2个表的基数
     * @param t1pkey         第1个表的所用连接字段是否是主键
     * @param t2pkey         第2个表的所用连接字段是否是主键
     * @param stats          表统计信息，通过表名（非别名）引用
     * @param tableAliasToId 表别名到表id的映射
     * @return 连接操作的基数
     */
    public static int estimateTableJoinCardinality(Predicate.Op joinOp,
                                                   String table1Alias, String table2Alias, String field1PureName,
                                                   String field2PureName, int card1, int card2, boolean t1pkey,
                                                   boolean t2pkey, Map<String, TableStats> stats,
                                                   Map<String, Integer> tableAliasToId) {
        int card = 1;
        // 1.对于等值连接（equality joins）
        if (joinOp.equals(Predicate.Op.EQUALS)) {
            // 1.1 当其中一个属性是主键时，连接产生的元组数量不能大于非主键属性的基数
            if (t1pkey || t2pkey) {
                card = Math.min(card1, card2);
            } else {
                // 1.2 当没有主键时，很难准确说明输出的大小，这里使用一个简单的启发式方法是可以的（比如，取两个表中较大的那个表的大小）
                card = Math.max(card1, card2);
            }
        } else {
            // 2.对于范围扫描（range scans），同样很难准确说明大小，输出的大小应该与输入的大小成比例，可以假设笛卡尔积的固定比例会被范围扫描输出（比如30%）
            card = (int) (0.3 * card1 * card2);
        }
        return card <= 0 ? 1 : card;
    }

    /**
     * 用于枚举指定向量中给定大小的所有子集的辅助方法。
     *
     * @param v    需要获取子集的向量
     * @param size 感兴趣的子集大小
     * @return 返回指定大小的所有子集的集合
     */
    public <T> Set<Set<T>> enumerateSubsets(List<T> v, int size) {
        // 创建结果集，存储元素集(即元素是一个集合)
        Set<Set<T>> els = new HashSet<>();
        // 全排列枚举
        dfs(els, v, size, 0, new ArrayList<>());
        return els;
    }

    /**
     * dfs进行全排列搜素
     *
     * @param els    全局变量，{@link #enumerateSubsets}中所需的结果集
     * @param v      全局变量，{@link #enumerateSubsets}中使用的列表
     * @param size   全局变量，{@link #enumerateSubsets}结果集中元素集的大小
     * @param curIdx 列表v的当前索引
     * @param path   当前枚举的排列
     * @param <T>
     */
    private <T> void dfs(Set<Set<T>> els, List<T> v, int size, int curIdx, List<T> path) {
        if (path.size() == size) {
            els.add(new HashSet<>(path));
            return;
        }
        // TODO:注意的剪枝使用的是列表的长度v.size()，而不是所需元素集的大小size
        if (curIdx >= v.size()) {
            return;
        }
        path.add(v.get(curIdx));
        dfs(els, v, size, curIdx + 1, path);
        path.remove(path.size() - 1);
        dfs(els, v, size, curIdx + 1, path);
    }

    /**
     * 在指定的表上计算一个逻辑的、合理高效的连接。
     * 参见PS4获取关于如何实现的提示。
     *
     * @param stats               连接中涉及的每个表的统计信息，通过基表名称引用，而不是别名
     * @param filterSelectivities 连接中每个表上的过滤谓词的选择性，通过表别名引用（如果没有别名，则使用基表名称）
     * @param explain             指示你的代码是否应该解释其查询计划或仅仅执行它
     * @return 一个List<LogicalJoinNode>，用于存储应该按照左深顺序执行的连接
     * @throws ParsingException 当统计信息或过滤选择性中缺少连接中的表时，或发生其他内部错误时抛出
     */
    public List<LogicalJoinNode> orderJoins(
            Map<String, TableStats> stats,
            Map<String, Double> filterSelectivities, boolean explain)
            throws ParsingException {

        /**
         * TODO:实现方案参考lab3文档：
         *      1. j = set of join nodes
         *      2. for (i in 1...|j|):
         *      3.     for s in {all length i subsets of j}
         *      4.       bestPlan = {}
         *      5.       for s' in {all length d-1 subsets of s}
         *      6.            subplan = optjoin(s')
         *      7.            plan = best way to join (s-s') to subplan
         *      8.            if (cost(plan) < cost(bestPlan))
         *      9.               bestPlan = plan
         *      10.      optjoin(s) = bestPlan
         *      11. return optjoin(j)
         */

        // 初始化全局缓存PlanCache
        PlanCache planCache = new PlanCache();
        // 该算法采用了动态规划进行计算，枚举顺序是从小到大，确定了动态规划顺序也是从小到大
        for (int i = 1; i <= joins.size(); i++) {
            Set<Set<LogicalJoinNode>> sets = enumerateSubsets(joins, i);
            for (Set<LogicalJoinNode> set : sets) {
                // 初始化当前集合的最佳连接顺序对应的CostCard
                CostCard bestPlanCC = new CostCard();
                bestPlanCC.cost = Double.MAX_VALUE;
                // 枚举要删除的连接joinNodeToRemove
                for (LogicalJoinNode joinNodeToRemove : set) {
                    // 计算当前集合的最佳连接顺序
                    CostCard currentPlanCC = computeCostAndCardOfSubplan(stats, filterSelectivities, joinNodeToRemove, set, bestPlanCC.cost, planCache);
                    // 因为computeCostAndCardOfSubplan已经考虑过"当前集合的最佳连接顺序的成本是否小于当前集合的最佳连接顺序的成本"的判断，这里就无需在判断，直接判断是否为空就行
                    if (currentPlanCC != null) {
                        bestPlanCC = currentPlanCC;
                    }
                }
                // 将当前集合的最佳连接顺序添加到缓存中
                if (bestPlanCC.plan != null) {
                    planCache.addPlan(set, bestPlanCC.cost, bestPlanCC.card, bestPlanCC.plan);
                }
            }
        }

        // 打印最佳连接顺序
        if (explain) {
            printJoins(joins, planCache, stats, filterSelectivities);
        }

        return planCache.getOrder(new HashSet<>(joins));
    }

    // ===================== Private Methods =================================

    /**
     * 这是一个辅助方法，用于计算将joinToRemove连接到joinSet的成本和基数（joinSet应该包含joinToRemove）。
     * 前提是所有大小为joinSet.size() - 1的子集都已经计算完成并存储在PlanCache pc中。
     *
     * @param stats               所有表的统计信息，通过表名而不是别名来引用 (参见 {@link #orderJoins})
     * @param filterSelectivities 每个表上过滤器的选择性（表通过别名标识，如果没有别名则使用表名）
     * @param joinToRemove        要从joinSet中移除的连接
     * @param joinSet             正在考虑的连接集合
     * @param bestCostSoFar       目前为止连接joinSet的最佳方式
     *                            （从之前对该joinSet调用computeCostAndCardOfSubplan的最小值，来自返回的CostCard）
     * @param pc                  用于此连接的PlanCache；应该包含所有大小为joinSet.size()-1的子计划
     * @return 一个描述成本、基数和最优子计划的{@link CostCard}对象
     * @throws ParsingException 当stats、filterSelectivities或pc对象缺少连接中涉及的表时抛出
     */
    @SuppressWarnings("unchecked")
    private CostCard computeCostAndCardOfSubplan(
            Map<String, TableStats> stats,
            Map<String, Double> filterSelectivities,
            LogicalJoinNode joinToRemove, Set<LogicalJoinNode> joinSet,
            double bestCostSoFar, PlanCache pc) throws ParsingException {

        LogicalJoinNode j = joinToRemove;

        List<LogicalJoinNode> prevBest;

        if (this.p.getTableId(j.t1Alias) == null)
            throw new ParsingException("Unknown table " + j.t1Alias);
        if (this.p.getTableId(j.t2Alias) == null)
            throw new ParsingException("Unknown table " + j.t2Alias);

        // 获取所删除连接joinToRemove对应表的相关信息
        String table1Name = Database.getCatalog().getTableName(this.p.getTableId(j.t1Alias));
        String table2Name = Database.getCatalog().getTableName(this.p.getTableId(j.t2Alias));
        String table1Alias = j.t1Alias;
        String table2Alias = j.t2Alias;

        // 新建连接集合，删除指定的连接joinToRemove
        Set<LogicalJoinNode> news = new HashSet<>(joinSet);
        news.remove(j);

        double t1cost, t2cost;
        int t1card, t2card;
        boolean leftPkey, rightPkey;

        // 连接集合joinSet移除一个连接join之后就为空，说明传入的joinSet只含有一个join
        if (news.isEmpty()) {
            prevBest = new ArrayList<>();
            // 获取所删除连接joinToRemove对应第1个表的扫描成本，基数和对应字段是否是主键
            t1cost = stats.get(table1Name).estimateScanCost();
            t1card = stats.get(table1Name).estimateTableCardinality(filterSelectivities.get(j.t1Alias));
            leftPkey = isPkey(j.t1Alias, j.f1PureName);
            // 获取所删除连接joinToRemove对应第2个表的扫描成本，基数和对应字段是否是主键
            t2cost = table2Alias == null ? 0 : stats.get(table2Name).estimateScanCost();
            t2card = table2Alias == null ? 0 : stats.get(table2Name).estimateTableCardinality(filterSelectivities.get(j.t2Alias));
            rightPkey = table2Alias != null && isPkey(table2Alias, j.f2PureName);
        } else {
            // news不为空，则需找出将j连接到news的最佳方式，获取pc中可能存在的news对应的最佳连接顺序
            prevBest = pc.getOrder(news);

            // 如果pc中不存在的news对应的最佳连接顺序，就不用继续计算
            if (prevBest == null) {
                return null;
            }

            double prevBestCost = pc.getCost(news);
            int bestCard = pc.getCard(news);

            /**
             * TODO:
             *  为了保证joinSet生成的是合法的连接树，则必须保证新加入的join节点的左表或右表在prevBest对应连接树中存在。
             *  即保证新加入的join能按照连接树的形式与prevBest对应连接树拼接起来。
             */
            // 所删除连接joinToRemove对应第1个表在prevBest中，即在prevBest对应连接树中存在
            if (doesJoin(prevBest, table1Alias)) {
                // 因为所删除连接joinToRemove对应第1个表在prevBest对应连接树中，则其表对应的扫描成本，基数和对应字段是否是主键等信息，则直接使用prevBest对应顺序连接的成本，基数和主键信息
                t1cost = prevBestCost;
                t1card = bestCard;
                leftPkey = hasPkey(prevBest);

                // 获取所删除连接joinToRemove对应第2个表的扫描成本，基数和对应字段是否是主键
                t2cost = j.t2Alias == null ? 0 : stats.get(table2Name).estimateScanCost();
                t2card = j.t2Alias == null ? 0 : stats.get(table2Name).estimateTableCardinality(filterSelectivities.get(j.t2Alias));
                rightPkey = j.t2Alias != null && isPkey(j.t2Alias, j.f2PureName);
            } else if (doesJoin(prevBest, j.t2Alias)) {
                // 所删除连接joinToRemove对应第2个表在prevBest中，即在prevBest对应连接树中存在
                // 获取所删除连接joinToRemove对应第1个表的扫描成本，基数和对应字段是否是主键
                t1cost = stats.get(table1Name).estimateScanCost();
                t1card = stats.get(table1Name).estimateTableCardinality(filterSelectivities.get(j.t1Alias));
                leftPkey = isPkey(j.t1Alias, j.f1PureName);

                // 因为所删除连接joinToRemove对应第2个表在prevBest对应连接树中，则其表对应的扫描成本，基数和对应字段是否是主键等信息，则直接使用prevBest对应顺序连接的成本，基数和主键信息
                t2cost = prevBestCost;
                t2card = bestCard;
                rightPkey = hasPkey(prevBest);
            } else {
                // 此情况表示无法为joinToRemove找到一个与prevBest对应连接树进行拼接的连接顺序，直接返回null
                return null;
            }
        }

        // 计算所删除连接joinToRemove的连接成本
        double cost1 = estimateJoinCost(j, t1card, t2card, t1cost, t2cost);
        // 交换所删除连接joinToRemove对应表的连接顺序
        LogicalJoinNode j2 = j.swapInnerOuter();
        // 计算所删除连接joinToRemove对应表顺序交换后的连接成本
        double cost2 = estimateJoinCost(j2, t2card, t1card, t2cost, t1cost);
        // 如果交换后连接成本更低，则交换连接顺序
        if (cost2 < cost1) {
            boolean tmp;
            j = j2;
            cost1 = cost2;
            tmp = rightPkey;
            rightPkey = leftPkey;
            leftPkey = tmp;
        }
        // 剪枝
        if (cost1 >= bestCostSoFar)
            return null;

        // 计算joinToRemove与prevBest对应连接树进行拼接后的连接成本和基数
        CostCard cc = new CostCard();
        cc.card = estimateJoinCardinality(j, t1card, t2card, leftPkey, rightPkey, stats);
        cc.cost = cost1;
        cc.plan = new ArrayList<>(prevBest);
        // 因为prevBest是先处理过的，joinToRemove是当前处理的，则将该连接添加到prevBest后面
        cc.plan.add(j);
        return cc;
    }

    /**
     * 检查指定的表是否在连接列表中，如果在则返回true，否则返回false
     */
    private boolean doesJoin(List<LogicalJoinNode> joinlist, String table) {
        for (LogicalJoinNode j : joinlist) {
            if (j.t1Alias.equals(table)
                    || (j.t2Alias != null && j.t2Alias.equals(table)))
                return true;
        }
        return false;
    }

    /**
     * 检查字段是否是指定表的主键，如果是则返回true，否则返回false
     *
     * @param tableAlias 查询中表的别名
     * @param field      字段的纯名称
     */
    private boolean isPkey(String tableAlias, String field) {
        int tid1 = p.getTableId(tableAlias);
        String pkey1 = Database.getCatalog().getPrimaryKey(tid1);

        return pkey1.equals(field);
    }

    /**
     * 如果连接列表中的某个连接包含主键字段，则返回true
     */
    private boolean hasPkey(List<LogicalJoinNode> joinlist) {
        for (LogicalJoinNode j : joinlist) {
            if (isPkey(j.t1Alias, j.f1PureName)
                    || (j.t2Alias != null && isPkey(j.t2Alias, j.f2PureName)))
                return true;
        }
        return false;

    }

    /**
     * 帮助函数，用于显示一个包含指定连接列表树形表示的Swing窗口。
     * 参见 {@link #orderJoins}，当analyze标志为true时可能会调用此函数。
     *
     * @param js            要可视化的连接计划
     * @param pc            构建最优计划时累积的PlanCache
     * @param stats         基表的表统计信息
     * @param selectivities 每个表上过滤器的选择性（表通过别名标识，如果没有别名则使用表名）
     */
    private void printJoins(List<LogicalJoinNode> js, PlanCache pc,
                            Map<String, TableStats> stats,
                            Map<String, Double> selectivities) {

        JFrame f = new JFrame("Join Plan for " + p.getQuery());

        // Set the default close operation for the window,
        // or else the program won't exit when clicking close button
        f.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);

        f.setVisible(true);

        f.setSize(300, 500);

        Map<String, DefaultMutableTreeNode> m = new HashMap<>();

        // int numTabs = 0;

        // int k;
        DefaultMutableTreeNode root = null, treetop = null;
        HashSet<LogicalJoinNode> pathSoFar = new HashSet<>();
        boolean neither;

        System.out.println(js);
        for (LogicalJoinNode j : js) {
            pathSoFar.add(j);
            System.out.println("PATH SO FAR = " + pathSoFar);

            String table1Name = Database.getCatalog().getTableName(
                    this.p.getTableId(j.t1Alias));
            String table2Name = Database.getCatalog().getTableName(
                    this.p.getTableId(j.t2Alias));

            // Double c = pc.getCost(pathSoFar);
            neither = true;

            root = new DefaultMutableTreeNode("Join " + j + " (Cost ="
                    + pc.getCost(pathSoFar) + ", card = "
                    + pc.getCard(pathSoFar) + ")");
            DefaultMutableTreeNode n = m.get(j.t1Alias);
            if (n == null) { // never seen this table before
                n = new DefaultMutableTreeNode(j.t1Alias
                        + " (Cost = "
                        + stats.get(table1Name).estimateScanCost()
                        + ", card = "
                        + stats.get(table1Name).estimateTableCardinality(
                        selectivities.get(j.t1Alias)) + ")");
                root.add(n);
            } else {
                // make left child root n
                root.add(n);
                neither = false;
            }
            m.put(j.t1Alias, root);

            n = m.get(j.t2Alias);
            if (n == null) { // never seen this table before

                n = new DefaultMutableTreeNode(
                        j.t2Alias == null ? "Subplan"
                                : (j.t2Alias
                                + " (Cost = "
                                + stats.get(table2Name)
                                .estimateScanCost()
                                + ", card = "
                                + stats.get(table2Name)
                                .estimateTableCardinality(
                                        selectivities
                                                .get(j.t2Alias)) + ")"));
                root.add(n);
            } else {
                // make right child root n
                root.add(n);
                neither = false;
            }
            m.put(j.t2Alias, root);

            // unless this table doesn't join with other tables,
            // all tables are accessed from root
            if (!neither) {
                for (String key : m.keySet()) {
                    m.put(key, root);
                }
            }

            treetop = root;
        }

        JTree tree = new JTree(treetop);
        JScrollPane treeView = new JScrollPane(tree);

        tree.setShowsRootHandles(true);

        // Set the icon for leaf nodes.
        ImageIcon leafIcon = new ImageIcon("join.jpg");
        DefaultTreeCellRenderer renderer = new DefaultTreeCellRenderer();
        renderer.setOpenIcon(leafIcon);
        renderer.setClosedIcon(leafIcon);

        tree.setCellRenderer(renderer);

        f.setSize(300, 500);

        f.add(treeView);
        for (int i = 0; i < tree.getRowCount(); i++) {
            tree.expandRow(i);
        }

        if (js.size() == 0) {
            f.add(new JLabel("No joins in plan."));
        }

        f.pack();

    }

}
