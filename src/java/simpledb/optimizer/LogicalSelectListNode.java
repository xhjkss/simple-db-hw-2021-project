package simpledb.optimizer;

/**
 * LogicalSelectListNode表示LogicalQueryPlan中选择列表中的一个子句
 */
public class LogicalSelectListNode {
    /**
     * 被选择的字段名称；该名称可以（可选地）带有表名或别名限定
     */
    public final String fname;

    /**
     * 对该字段的聚合操作（如果有的话）
     */
    public final String aggOp;

    public LogicalSelectListNode(String aggOp, String fname) {
        this.aggOp = aggOp;
        this.fname = fname;
    }
}
