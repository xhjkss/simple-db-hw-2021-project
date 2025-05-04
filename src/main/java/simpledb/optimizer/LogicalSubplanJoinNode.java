package simpledb.optimizer;

import simpledb.execution.OpIterator;
import simpledb.execution.Predicate;

/**
 * LogicalSubplanJoinNode表示在LogicalQueryPlan中将一个表连接到子计划所需的状态 -- 继承自{@link LogicalJoinNode}；t2和f2应始终为null
 */
public class LogicalSubplanJoinNode extends LogicalJoinNode {

    /**
     * 连接的子计划（用于内表）
     */
    final OpIterator subPlan;

    public LogicalSubplanJoinNode(String table1, String joinField1, OpIterator sp, Predicate.Op pred) {
        t1Alias = table1;
        String[] tmps = joinField1.split("[.]");
        if (tmps.length > 1)
            f1PureName = tmps[tmps.length - 1];
        else
            f1PureName = joinField1;
        f1QuantifiedName = t1Alias + "." + f1PureName;
        subPlan = sp;
        p = pred;
    }

    @Override
    public int hashCode() {
        return t1Alias.hashCode() + f1PureName.hashCode() + subPlan.hashCode();
    }

    @Override
    public boolean equals(Object o) {
        LogicalJoinNode j2 = (LogicalJoinNode) o;
        if (!(o instanceof LogicalSubplanJoinNode))
            return false;

        return (j2.t1Alias.equals(t1Alias) && j2.f1PureName.equals(f1PureName) && ((LogicalSubplanJoinNode) o).subPlan.equals(subPlan));
    }

    public LogicalSubplanJoinNode swapInnerOuter() {
        return new LogicalSubplanJoinNode(t1Alias, f1PureName, subPlan, p);
    }

}
