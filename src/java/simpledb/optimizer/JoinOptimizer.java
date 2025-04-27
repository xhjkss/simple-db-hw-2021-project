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
            }else {
                // 1.2 当没有主键时，很难准确说明输出的大小，这里使用一个简单的启发式方法是可以的（比如，取两个表中较大的那个表的大小）
                card = Math.max(card1, card2);
            }
        }else {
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
        Set<Set<T>> els = new HashSet<>();
        els.add(new HashSet<>());
        // Iterator<Set> it;
        // long start = System.currentTimeMillis();

        for (int i = 0; i < size; i++) {
            Set<Set<T>> newels = new HashSet<>();
            for (Set<T> s : els) {
                for (T t : v) {
                    Set<T> news = new HashSet<>(s);
                    if (news.add(t))
                        newels.add(news);
                }
            }
            els = newels;
        }

        return els;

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

        // some code goes here
        //Replace the following
        return joins;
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

        String table1Name = Database.getCatalog().getTableName(
                this.p.getTableId(j.t1Alias));
        String table2Name = Database.getCatalog().getTableName(
                this.p.getTableId(j.t2Alias));
        String table1Alias = j.t1Alias;
        String table2Alias = j.t2Alias;

        Set<LogicalJoinNode> news = new HashSet<>(joinSet);
        news.remove(j);

        double t1cost, t2cost;
        int t1card, t2card;
        boolean leftPkey, rightPkey;

        if (news.isEmpty()) { // base case -- both are base relations
            prevBest = new ArrayList<>();
            t1cost = stats.get(table1Name).estimateScanCost();
            t1card = stats.get(table1Name).estimateTableCardinality(
                    filterSelectivities.get(j.t1Alias));
            leftPkey = isPkey(j.t1Alias, j.f1PureName);

            t2cost = table2Alias == null ? 0 : stats.get(table2Name)
                    .estimateScanCost();
            t2card = table2Alias == null ? 0 : stats.get(table2Name)
                    .estimateTableCardinality(
                            filterSelectivities.get(j.t2Alias));
            rightPkey = table2Alias != null && isPkey(table2Alias,
                    j.f2PureName);
        } else {
            // news is not empty -- figure best way to join j to news
            prevBest = pc.getOrder(news);

            // possible that we have not cached an answer, if subset
            // includes a cross product
            if (prevBest == null) {
                return null;
            }

            double prevBestCost = pc.getCost(news);
            int bestCard = pc.getCard(news);

            // estimate cost of right subtree
            if (doesJoin(prevBest, table1Alias)) { // j.t1 is in prevBest
                t1cost = prevBestCost; // left side just has cost of whatever
                // left
                // subtree is
                t1card = bestCard;
                leftPkey = hasPkey(prevBest);

                t2cost = j.t2Alias == null ? 0 : stats.get(table2Name)
                        .estimateScanCost();
                t2card = j.t2Alias == null ? 0 : stats.get(table2Name)
                        .estimateTableCardinality(
                                filterSelectivities.get(j.t2Alias));
                rightPkey = j.t2Alias != null && isPkey(j.t2Alias,
                        j.f2PureName);
            } else if (doesJoin(prevBest, j.t2Alias)) { // j.t2 is in prevbest
                // (both
                // shouldn't be)
                t2cost = prevBestCost; // left side just has cost of whatever
                // left
                // subtree is
                t2card = bestCard;
                rightPkey = hasPkey(prevBest);
                t1cost = stats.get(table1Name).estimateScanCost();
                t1card = stats.get(table1Name).estimateTableCardinality(
                        filterSelectivities.get(j.t1Alias));
                leftPkey = isPkey(j.t1Alias, j.f1PureName);

            } else {
                // don't consider this plan if one of j.t1 or j.t2
                // isn't a table joined in prevBest (cross product)
                return null;
            }
        }

        // case where prevbest is left
        double cost1 = estimateJoinCost(j, t1card, t2card, t1cost, t2cost);

        LogicalJoinNode j2 = j.swapInnerOuter();
        double cost2 = estimateJoinCost(j2, t2card, t1card, t2cost, t1cost);
        if (cost2 < cost1) {
            boolean tmp;
            j = j2;
            cost1 = cost2;
            tmp = rightPkey;
            rightPkey = leftPkey;
            leftPkey = tmp;
        }
        if (cost1 >= bestCostSoFar)
            return null;

        CostCard cc = new CostCard();

        cc.card = estimateJoinCardinality(j, t1card, t2card, leftPkey,
                rightPkey, stats);
        cc.cost = cost1;
        cc.plan = new ArrayList<>(prevBest);
        cc.plan.add(j); // prevbest is left -- add new join to end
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
