package simpledb.optimizer;

import simpledb.common.Catalog;
import simpledb.common.Database;
import simpledb.ParsingException;
import simpledb.common.Type;
import simpledb.execution.*;
import simpledb.storage.*;
import simpledb.transaction.TransactionId;

import java.util.*;
import java.io.File;

/**
 * LogicalPlan表示一个已经通过解析器处理并准备由优化器处理的逻辑查询计划。
 * <p>
 * LogicalPlan由表扫描节点、连接节点、过滤节点、选择列表和分组字段的集合组成。
 * LogicalPlan只能表示具有一个聚合字段和一个分组字段的查询。
 * <p>
 * LogicalPlan可以使用{@link #physicalPlan}方法转换为物理（优化的）计划，该方法使用{@link JoinOptimizer}来优化连接顺序并为连接选择最佳实现。
 */
public class LogicalPlan {
    private List<LogicalJoinNode> joins;
    private final List<LogicalScanNode> tables;
    private final List<LogicalFilterNode> filters;
    private final Map<String, OpIterator> subplanMap;
    private final Map<String, Integer> tableMap;

    private final List<LogicalSelectListNode> selectList;
    private String groupByField = null;
    private boolean hasAgg = false;
    private String aggOp;
    private String aggField;
    private boolean oByAsc, hasOrderBy = false;
    private String oByField;
    private String query;
//    private Query owner;

    /**
     * 构造函数 -- 生成一个空的逻辑计划
     */
    public LogicalPlan() {
        joins = new ArrayList<>();
        filters = new ArrayList<>();
        tables = new ArrayList<>();
        subplanMap = new HashMap<>();
        tableMap = new HashMap<>();

        selectList = new ArrayList<>();
        this.query = "";
    }

    /**
     * 设置与此计划相关的查询文本。不会解析指定的查询 -- 此方法仅用于使对象能够打印其表示的SQL。
     *
     * @param query 与此计划关联的查询文本
     */
    public void setQuery(String query) {
        this.query = query;
    }

    /**
     * 通过{@link #setQuery}获取与此计划关联的查询文本。
     */
    public String getQuery() {
        return query;
    }

    /**
     * 给定一个表别名，返回表对象的id（此id可以提供给{@link Catalog#getDatabaseFile(int)}）。
     * 别名是通过{@link #addScan}添加基表时添加的。
     *
     * @param alias 要返回表id的表别名
     * @return 对应于别名的表的id，如果别名未知则返回null
     */
    public Integer getTableId(String alias) {
        return tableMap.get(alias);
    }

    public Map<String, Integer> getTableAliasToIdMapping() {
        return this.tableMap;
    }

    /**
     * 向逻辑计划添加一个新的过滤器
     *
     * @param field         过滤器应用的字段名称。
     *                      这可以是一个完全限定的字段（tablename.field或alias.field），或者是一个不带表名限定符的唯一字段名称。
     *                      如果是一个模糊的名称，将会抛出ParsingException
     * @param p             过滤器的谓词
     * @param constantValue 用于与谓词比较的常量；
     *                      如果field是整数字段，这应该是一个表示整数的字符串
     * @throws ParsingException 如果field不在通过{@link #addScan}添加的表中，或者field是模糊的（例如，两个表包含一个名为field的字段）
     */
    public void addFilter(String field, Predicate.Op p, String constantValue) throws ParsingException {
        field = disambiguateName(field);
        String table = field.split("[.]")[0];

        LogicalFilterNode lf = new LogicalFilterNode(table, field.split("[.]")[1], p, constantValue);
        filters.add(lf);
    }

    /**
     * 在两个不同表的两个字段之间添加一个连接。
     *
     * @param joinField1 第一个连接字段的名称。
     *                   这可以是一个完全限定名（例如，tableName.field或alias.field）或者是一个未限定的唯一字段名称。
     *                   如果名称模糊或未知，将抛出ParsingException。
     * @param joinField2 第二个连接字段的名称
     * @param pred       连接谓词
     * @throws ParsingException 如果任一字段模糊，或者不在通过{@link #addScan}添加的表中
     */
    public void addJoin(String joinField1, String joinField2, Predicate.Op pred) throws ParsingException {
        joinField1 = disambiguateName(joinField1);
        joinField2 = disambiguateName(joinField2);
        String table1Alias = joinField1.split("[.]")[0];
        String table2Alias = joinField2.split("[.]")[0];
        String pureField1 = joinField1.split("[.]")[1];
        String pureField2 = joinField2.split("[.]")[1];

        if (table1Alias.equals(table2Alias))
            throw new ParsingException("Cannot join on two fields from same table");
        LogicalJoinNode lj = new LogicalJoinNode(table1Alias, table2Alias, pureField1, pureField2, pred);
        System.out.println("Added join between " + joinField1 + " and " + joinField2);
        joins.add(lj);

    }

    /**
     * 在字段和子查询之间添加一个连接。
     *
     * @param joinField1 第一个连接字段的名称。
     *                   这可以是一个完全限定名（例如，tableName.field或alias.field）或者是一个未限定的唯一字段名称。
     *                   如果名称模糊或未知，将抛出ParsingException。
     * @param joinField2 要连接的子查询 -- 子查询的连接字段是查询结果集中的第一个字段
     * @param pred       连接谓词
     * @throws ParsingException 如果任一字段模糊，或者不在通过{@link #addScan}添加的表中
     */
    public void addJoin(String joinField1, OpIterator joinField2, Predicate.Op pred) throws ParsingException {
        joinField1 = disambiguateName(joinField1);

        String table1 = joinField1.split("[.]")[0];
        String pureField = joinField1.split("[.]")[1];

        LogicalSubplanJoinNode lj = new LogicalSubplanJoinNode(table1, pureField, joinField2, pred);
        System.out.println("Added subplan join on " + joinField1);
        joins.add(lj);
    }

    /**
     * 向计划添加一个扫描。
     * 计划访问的每个表的别名都需要添加一个扫描节点。
     *
     * @param table 计划访问的表的id（可以使用{@link Catalog#getDatabaseFile}解析为DbFile）
     * @param name  计划中表的别名
     */
    public void addScan(int table, String name) {
        System.out.println("Added scan of table " + name);
        tables.add(new LogicalScanNode(table, name));
        tableMap.put(name, table);
    }

    /**
     * 向查询的选择列表中添加指定的字段/聚合组合。
     * 查询输出字段的顺序是：最右边的字段是通过addProjectField首先添加的字段。
     *
     * @param fname 要添加到输出的字段
     * @param aggOp 对该字段的聚合操作
     * @throws ParsingException
     */
    public void addProjectField(String fname, String aggOp) throws ParsingException {
        fname = disambiguateName(fname);
        if (fname.equals("*"))
            fname = "null.*";
        System.out.println("Added select list field " + fname);
        if (aggOp != null) {
            System.out.println("\t with aggregator " + aggOp);
        }
        selectList.add(new LogicalSelectListNode(aggOp, fname));
    }

    /**
     * 向查询添加一个带有指定分组的字段聚合。
     * SimpleDb只支持单个聚合表达式和GROUP BY字段。
     *
     * @param op     聚合运算符
     * @param afield 要聚合的字段
     * @param gfield 用于分组的字段
     * @throws ParsingException
     */
    public void addAggregate(String op, String afield, String gfield) throws ParsingException {
        afield = disambiguateName(afield);
        if (gfield != null)
            gfield = disambiguateName(gfield);
        aggOp = op;
        aggField = afield;
        groupByField = gfield;
        hasAgg = true;
    }

    /**
     * 在指定字段上添加ORDER BY表达式，按指定顺序排序。
     * SimpleDb只支持单个ORDER BY字段。
     *
     * @param field 要排序的字段
     * @param asc   如果为true则按升序排序，如果为false则按降序排序
     * @throws ParsingException
     */
    public void addOrderBy(String field, boolean asc) throws ParsingException {
        field = disambiguateName(field);
        oByField = field;
        oByAsc = asc;
        hasOrderBy = true;
    }

    /**
     * 通过查看所有通过{@link #addScan}添加的表，尝试找出给定字段名属于哪个表。
     *
     * @return 一个形如tableAlias.name的完全限定名称。如果name参数已经是带有表名限定的，则直接返回name。
     * @throws ParsingException 如果在任何表中都找不到该字段，或者该字段有歧义（出现在多个表中）
     */
    String disambiguateName(String name) throws ParsingException {
        String[] fields = name.split("[.]");
        if (fields.length == 2 && (!fields[0].equals("null")))
            return name;
        if (fields.length > 2)
            throw new ParsingException("Field " + name + " is not a valid field reference.");
        if (fields.length == 2)
            name = fields[1];
        if (name.equals("*")) return name;
        //now look for occurrences of name in all of the tables
        Iterator<LogicalScanNode> tableIt = tables.iterator();
        String tableName = null;
        while (tableIt.hasNext()) {
            LogicalScanNode table = tableIt.next();
            try {
                TupleDesc td = Database.getCatalog().getDatabaseFile(table.t).getTupleDesc();
//                int id = 
                td.fieldNameToIndex(name);
                if (tableName == null) {
                    tableName = table.alias;
                } else {
                    throw new ParsingException("Field " + name + " appears in multiple tables; disambiguate by referring to it as tablename." + name);
                }
            } catch (NoSuchElementException e) {
                //ignore
            }
        }
        if (tableName != null)
            return tableName + "." + name;
        else
            throw new ParsingException("Field " + name + " does not appear in any tables.");

    }

    /**
     * 将聚合运算符名称s转换为Aggregator.op操作。
     *
     * @throws ParsingException 如果s不是有效的运算符名称
     */
    static Aggregator.Op getAggOp(String s) throws ParsingException {
        s = s.toUpperCase();
        if (s.equals("AVG")) return Aggregator.Op.AVG;
        if (s.equals("SUM")) return Aggregator.Op.SUM;
        if (s.equals("COUNT")) return Aggregator.Op.COUNT;
        if (s.equals("MIN")) return Aggregator.Op.MIN;
        if (s.equals("MAX")) return Aggregator.Op.MAX;
        throw new ParsingException("Unknown predicate " + s);
    }

    /**
     * 将此LogicalPlan转换为由{@link OpIterator}表示的物理计划。
     * 通过使用{@link JoinOptimizer#orderJoins}来对计划中的连接进行排序，尝试找到最优计划。
     *
     * @param t              返回的OpIterator将作为其一部分运行的事务
     * @param baseTableStats 一个HashMap，为LogicalPlan中使用的每个表提供一个{@link TableStats}对象。
     *                       这应该为计划引用的每个表有一个条目，而不是为每个表别名有一个条目（因此一个表t别名为t1和t2时在这个HashMap中只会有一个键为't'的条目）。
     * @param explain        指示是否应该输出可视化物理查询计划的标志。
     * @return 表示此计划的OpIterator。
     * @throws ParsingException 如果逻辑计划无效
     */
    public OpIterator physicalPlan(TransactionId t, Map<String, TableStats> baseTableStats, boolean explain) throws ParsingException {
        Iterator<LogicalScanNode> tableIt = tables.iterator();
        Map<String, String> equivMap = new HashMap<>();
        Map<String, Double> filterSelectivities = new HashMap<>();
        Map<String, TableStats> statsMap = new HashMap<>();

        while (tableIt.hasNext()) {
            LogicalScanNode table = tableIt.next();
            SeqScan ss = null;
            try {
                ss = new SeqScan(t, Database.getCatalog().getDatabaseFile(table.t).getId(), table.alias);
            } catch (NoSuchElementException e) {
                throw new ParsingException("Unknown table " + table.t);
            }

            subplanMap.put(table.alias, ss);
            String baseTableName = Database.getCatalog().getTableName(table.t);
            statsMap.put(baseTableName, baseTableStats.get(baseTableName));
            filterSelectivities.put(table.alias, 1.0);

        }

        for (LogicalFilterNode lf : filters) {
            OpIterator subplan = subplanMap.get(lf.tableAlias);
            if (subplan == null) {
                throw new ParsingException("Unknown table in WHERE clause " + lf.tableAlias);
            }

            Field f;
            Type ftyp;
            TupleDesc td = subplanMap.get(lf.tableAlias).getTupleDesc();

            try {//td.fieldNameToIndex(disambiguateName(lf.fieldPureName))
                ftyp = td.getFieldType(td.fieldNameToIndex(lf.fieldQuantifiedName));
            } catch (NoSuchElementException e) {
                throw new ParsingException("Unknown field in filter expression " + lf.fieldQuantifiedName);
            }
            if (ftyp == Type.INT_TYPE)
                f = new IntField(new Integer(lf.c));
            else
                f = new StringField(lf.c, Type.STRING_LEN);

            Predicate p = null;
            try {
                p = new Predicate(subplan.getTupleDesc().fieldNameToIndex(lf.fieldQuantifiedName), lf.p, f);
            } catch (NoSuchElementException e) {
                throw new ParsingException("Unknown field " + lf.fieldQuantifiedName);
            }
            subplanMap.put(lf.tableAlias, new Filter(p, subplan));

            TableStats s = statsMap.get(Database.getCatalog().getTableName(this.getTableId(lf.tableAlias)));

            double sel = s.estimateSelectivity(subplan.getTupleDesc().fieldNameToIndex(lf.fieldQuantifiedName), lf.p, f);
            filterSelectivities.put(lf.tableAlias, filterSelectivities.get(lf.tableAlias) * sel);

            //s.addSelectivityFactor(estimateFilterSelectivity(lf,statsMap));
        }

        JoinOptimizer jo = new JoinOptimizer(this, joins);

        joins = jo.orderJoins(statsMap, filterSelectivities, explain);

        for (LogicalJoinNode lj : joins) {
            OpIterator plan1;
            OpIterator plan2;
            boolean isSubqueryJoin = lj instanceof LogicalSubplanJoinNode;
            String t1name, t2name;

            if (equivMap.get(lj.t1Alias) != null)
                t1name = equivMap.get(lj.t1Alias);
            else
                t1name = lj.t1Alias;

            if (equivMap.get(lj.t2Alias) != null)
                t2name = equivMap.get(lj.t2Alias);
            else
                t2name = lj.t2Alias;

            plan1 = subplanMap.get(t1name);

            if (isSubqueryJoin) {
                plan2 = ((LogicalSubplanJoinNode) lj).subPlan;
                if (plan2 == null)
                    throw new ParsingException("Invalid subquery.");
            } else {
                plan2 = subplanMap.get(t2name);
            }

            if (plan1 == null)
                throw new ParsingException("Unknown table in WHERE clause " + lj.t1Alias);
            if (plan2 == null)
                throw new ParsingException("Unknown table in WHERE clause " + lj.t2Alias);

            OpIterator j;
            j = JoinOptimizer.instantiateJoin(lj, plan1, plan2);
            subplanMap.put(t1name, j);

            if (!isSubqueryJoin) {
                subplanMap.remove(t2name);
                equivMap.put(t2name, t1name);  //keep track of the fact that this new node contains both tables
                //make sure anything that was equiv to lj.t2 (which we are just removed) is
                // marked as equiv to lj.t1 (which we are replacing lj.t2 with.)
                for (Map.Entry<String, String> s : equivMap.entrySet()) {
                    String val = s.getValue();
                    if (val.equals(t2name)) {
                        s.setValue(t1name);
                    }
                }

                // subplanMap.put(lj.t2, j);
            }

        }

        if (subplanMap.size() > 1) {
            throw new ParsingException("Query does not include join expressions joining all nodes!");
        }

        OpIterator node = subplanMap.entrySet().iterator().next().getValue();

        //walk the select list, to determine order in which to project output fields
        List<Integer> outFields = new ArrayList<>();
        List<Type> outTypes = new ArrayList<>();
        for (int i = 0; i < selectList.size(); i++) {
            LogicalSelectListNode si = selectList.get(i);
            if (si.aggOp != null) {
                outFields.add(groupByField != null ? 1 : 0);
                TupleDesc td = node.getTupleDesc();
//                int  id;
                try {
//                    id = 
                    td.fieldNameToIndex(si.fname);
                } catch (NoSuchElementException e) {
                    throw new ParsingException("Unknown field " + si.fname + " in SELECT list");
                }
                outTypes.add(Type.INT_TYPE);  //the type of all aggregate functions is INT

            } else if (hasAgg) {
                if (groupByField == null) {
                    throw new ParsingException("Field " + si.fname + " does not appear in GROUP BY list");
                }
                outFields.add(0);
                TupleDesc td = node.getTupleDesc();
                int id;
                try {
                    id = td.fieldNameToIndex(groupByField);
                } catch (NoSuchElementException e) {
                    throw new ParsingException("Unknown field " + groupByField + " in GROUP BY statement");
                }
                outTypes.add(td.getFieldType(id));
            } else if (si.fname.equals("null.*")) {
                TupleDesc td = node.getTupleDesc();
                for (i = 0; i < td.numFields(); i++) {
                    outFields.add(i);
                    outTypes.add(td.getFieldType(i));
                }
            } else {
                TupleDesc td = node.getTupleDesc();
                int id;
                try {
                    id = td.fieldNameToIndex(si.fname);
                } catch (NoSuchElementException e) {
                    throw new ParsingException("Unknown field " + si.fname + " in SELECT list");
                }
                outFields.add(id);
                outTypes.add(td.getFieldType(id));

            }
        }

        if (hasAgg) {
            TupleDesc td = node.getTupleDesc();
            Aggregate aggNode;
            try {
                aggNode = new Aggregate(node,
                        td.fieldNameToIndex(aggField),
                        groupByField == null ? Aggregator.NO_GROUPING : td.fieldNameToIndex(groupByField),
                        getAggOp(aggOp));
            } catch (NoSuchElementException | IllegalArgumentException e) {
                throw new simpledb.ParsingException(e);
            }
            node = aggNode;
        }

        if (hasOrderBy) {
            node = new OrderBy(node.getTupleDesc().fieldNameToIndex(oByField), oByAsc, node);
        }

        return new Project(outFields, outTypes, node);
    }

    public static void main(String[] argv) {
        // construct a 3-column table schema
        Type[] types = new Type[]{Type.INT_TYPE, Type.INT_TYPE, Type.INT_TYPE};
        String[] names = new String[]{"field0", "field1", "field2"};

        TupleDesc td = new TupleDesc(types, names);
        TableStats ts;
        Map<String, TableStats> tableMap = new HashMap<>();

        // create the tables, associate them with the data files
        // and tell the catalog about the schema  the tables.
        HeapFile table1 = new HeapFile(new File("some_data_file1.dat"), td);
        Database.getCatalog().addTable(table1, "t1");
        ts = new TableStats(table1.getId(), 1);
        tableMap.put("t1", ts);

        TransactionId tid = new TransactionId();

        LogicalPlan lp = new LogicalPlan();

        lp.addScan(table1.getId(), "t1");

        try {
            lp.addFilter("t1.field0", Predicate.Op.GREATER_THAN, "1");
        } catch (Exception ignored) {
        }

        /*
        SeqScan ss1 = new SeqScan(tid, table1.getId(), "t1");
        SeqScan ss2 = new SeqScan(tid, table2.getId(), "t2");

        // create a filter for the where condition
        Filter sf1 = new Filter(
                                new Predicate(0,
                                Predicate.Op.GREATER_THAN, new IntField(1)),  ss1);

        JoinPredicate p = new JoinPredicate(1, Predicate.Op.EQUALS, 1);
        Join j = new Join(p, sf1, ss2);
        */
        OpIterator j = null;
        try {
            j = lp.physicalPlan(tid, tableMap, false);
        } catch (ParsingException e) {
            e.printStackTrace();
            System.exit(0);
        }
        // and run it
        try {
            j.open();
            while (j.hasNext()) {
                Tuple tup = j.next();
                System.out.println(tup);
            }
            j.close();
            Database.getBufferPool().transactionComplete(tid);

        } catch (Exception e) {
            e.printStackTrace();
        }

    }

}
