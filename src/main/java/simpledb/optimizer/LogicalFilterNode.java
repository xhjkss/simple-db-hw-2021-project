package simpledb.optimizer;

import simpledb.execution.Predicate;

/**
 * LogicalFilterNode表示查询WHERE子句中过滤器的参数。
 * <p>
 * 过滤器的形式为 t.f p c
 * <p>
 * 其中t是表，f是t中的字段，p是谓词，c是常量
 */
public class LogicalFilterNode {
    /**
     * 过滤器所涉及的表的别名（如果没有别名则为表名）
     */
    public final String tableAlias;

    /**
     * 过滤器中的谓词
     */
    public final Predicate.Op p;

    /**
     * 过滤器右侧的常量
     */
    public final String c;

    /**
     * 过滤器中来自t的字段。
     * 这是纯字段名，不包含别名或表名
     */
    public final String fieldPureName;

    public final String fieldQuantifiedName;

    public LogicalFilterNode(String table, String field, Predicate.Op pred, String constant) {
        tableAlias = table;
        p = pred;
        c = constant;
        String[] tmps = field.split("[.]");
        if (tmps.length > 1)
            fieldPureName = tmps[tmps.length - 1];
        else
            fieldPureName = field;
        this.fieldQuantifiedName = tableAlias + "." + fieldPureName;
    }
}
