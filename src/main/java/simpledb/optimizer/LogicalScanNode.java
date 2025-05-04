package simpledb.optimizer;

import simpledb.common.Catalog;

/**
 * LogicalScanNode表示LogicalQueryPlan中FROM列表中的表
 */
public class LogicalScanNode {

    /**
     * 表在查询中使用的名称（别名）
     */
    public final String alias;

    /**
     * 表标识符（可以传递给{@link Catalog#getDatabaseFile}）用于获取DbFile
     */
    public final int t;

    public LogicalScanNode(int table, String tableAlias) {
        this.alias = tableAlias;
        this.t = table;
    }
}

