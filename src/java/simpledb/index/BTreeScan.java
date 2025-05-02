package simpledb.index;

import simpledb.common.Database;
import simpledb.common.DbException;
import simpledb.common.Type;
import simpledb.execution.IndexPredicate;
import simpledb.execution.OpIterator;
import simpledb.storage.DbFileIterator;
import simpledb.storage.Tuple;
import simpledb.storage.TupleDesc;
import simpledb.transaction.TransactionAbortedException;
import simpledb.transaction.TransactionId;

import java.util.*;

/**
 * 是一个操作符，它根据谓词条件按照排序顺序读取元组
 */
public class BTreeScan implements OpIterator {

    private static final long serialVersionUID = 1L;

    private boolean isOpen = false;
    private final TransactionId tid;
    private TupleDesc myTd;
    private IndexPredicate ipred = null;
    private transient DbFileIterator it;
    private String tablename;
    private String alias;

    /**
     * 创建一个B+树扫描器，作为指定事务的一部分来扫描指定的表。
     *
     * @param tid        此扫描所属的事务
     * @param tableid    要扫描的表
     * @param tableAlias 此表的别名（解析器需要）；返回的tupleDesc应该包含具有tableAlias.fieldName形式的字段名
     *                   （注意：此类不负责处理tableAlias或fieldName为null的情况。如果它们为null，不应崩溃，但结果名称可能是null.fieldName，tableAlias.null，或null.null）。
     * @param ipred      要匹配的索引谓词。如果为null，扫描将按排序顺序返回所有元组
     */
    public BTreeScan(TransactionId tid, int tableid, String tableAlias, IndexPredicate ipred) {
        this.tid = tid;
        this.ipred = ipred;
        reset(tableid, tableAlias);
    }

    /**
     * @return 返回操作符扫描的表的表名。这应该是数据库目录中表的实际名称
     */
    public String getTableName() {
        return this.tablename;
    }

    /**
     * @return 返回此操作符扫描的表的别名
     */
    public String getAlias() {
        return this.alias;
    }

    /**
     * 重置此操作符的tableid和tableAlias。
     *
     * @param tableid    要扫描的表
     * @param tableAlias 此表的别名（解析器需要）；返回的tupleDesc应该包含具有tableAlias.fieldName形式的字段名
     *                   （注意：此类不负责处理tableAlias或fieldName为null的情况。如果它们为null，不应崩溃，但结果名称可能是null.fieldName，tableAlias.null，或null.null）。
     */
    public void reset(int tableid, String tableAlias) {
        this.isOpen = false;
        this.alias = tableAlias;
        this.tablename = Database.getCatalog().getTableName(tableid);
        if (ipred == null) {
            this.it = Database.getCatalog().getDatabaseFile(tableid).iterator(tid);
        } else {
            this.it = ((BTreeFile) Database.getCatalog().getDatabaseFile(tableid)).indexIterator(tid, ipred);
        }
        myTd = Database.getCatalog().getTupleDesc(tableid);
        String[] newNames = new String[myTd.numFields()];
        Type[] newTypes = new Type[myTd.numFields()];
        for (int i = 0; i < myTd.numFields(); i++) {
            String name = myTd.getFieldName(i);
            Type t = myTd.getFieldType(i);

            newNames[i] = tableAlias + "." + name;
            newTypes[i] = t;
        }
        myTd = new TupleDesc(newTypes, newNames);
    }

    public BTreeScan(TransactionId tid, int tableid, IndexPredicate ipred) {
        this(tid, tableid, Database.getCatalog().getTableName(tableid), ipred);
    }

    public void open() throws DbException, TransactionAbortedException {
        if (isOpen)
            throw new DbException("double open on one OpIterator.");

        it.open();
        isOpen = true;
    }

    /**
     * 返回来自底层BTreeFile的TupleDesc，其字段名称以构造函数中的tableAlias字符串作为前缀。
     * 当连接包含相同字段名的表时，这个前缀变得很有用。
     *
     * @return 来自底层BTreeFile的TupleDesc，其字段名称以构造函数中的tableAlias字符串作为前缀。
     */
    public TupleDesc getTupleDesc() {
        return myTd;
    }

    public boolean hasNext() throws TransactionAbortedException, DbException {
        if (!isOpen)
            throw new IllegalStateException("iterator is closed");
        return it.hasNext();
    }

    public Tuple next() throws NoSuchElementException,
            TransactionAbortedException, DbException {
        if (!isOpen)
            throw new IllegalStateException("iterator is closed");

        return it.next();
    }

    public void close() {
        it.close();
        isOpen = false;
    }

    public void rewind() throws DbException, NoSuchElementException,
            TransactionAbortedException {
        close();
        open();
    }
}
