package simpledb.execution;

import simpledb.common.Database;
import simpledb.transaction.TransactionAbortedException;
import simpledb.transaction.TransactionId;
import simpledb.common.Type;
import simpledb.common.DbException;
import simpledb.storage.DbFileIterator;
import simpledb.storage.Tuple;
import simpledb.storage.TupleDesc;

import java.util.*;

/**
 * SeqScan（顺序扫描）是一种实现顺序扫描访问方法的方式，它会以无特定顺序（例如按照元组在磁盘上的物理存储布局）读取表中的每个元组。
 */
public class SeqScan implements OpIterator {

    private static final long serialVersionUID = 1L;

    /**
     * 该操作符所属的事务
     */
    private TransactionId tid;

    /**
     * 要扫描的表标识符
     */
    private int tableid;

    /**
     * 该表的别名
     */
    private String tableAlias;

    /**
     * 支持该操作符实现的底层 DbFileIterator
     */
    private DbFileIterator tuplesIterator;

    /**
     * 在指定事务中创建针对特定表的顺序扫描。
     *
     * @param tid        该扫描所属的事务
     * @param tableid    要扫描的表标识符
     * @param tableAlias 该表的别名（解析器所需）；返回的元组描述符(tupleDesc)应包含格式为tableAlias.fieldName的字段名
     *                   （注意：本类不处理tableAlias或fieldName为null的情况。即使为null也不应崩溃，
     *                   但生成的名称可能会是null.fieldName、tableAlias.null或null.null）。
     */
    public SeqScan(TransactionId tid, int tableid, String tableAlias) {
        this.tid = tid;
        this.tableid = tableid;
        this.tableAlias = tableAlias;
        // TODO:初始化所扫描表的元组迭代器
        this.tuplesIterator = Database.getCatalog().getDatabaseFile(tableid).iterator(tid);
    }

    /**
     * @return 返回该操作符所扫描的表的名称。该名称应当是数据库目录(catalog)中表的实际名称
     */
    public String getTableName() {
        return Database.getCatalog().getTableName(tableid);
    }

    /**
     * @return 返回该操作符所扫描表的别名
     */
    public String getAlias() {
        return tableAlias;
    }

    /**
     * 重置该操作符的表标识符(tableid)和表别名(tableAlias)
     *
     * @param tableid    要扫描的表标识符
     * @param tableAlias 该表的别名(解析器所需)；返回的元组描述符(tupleDesc)应包含格式为tableAlias.fieldName的字段名
     *                   (注意：本类不处理tableAlias或fieldName为null的情况。即使为null也不应崩溃，
     *                   但生成的名称可能会是null.fieldName、tableAlias.null或null.null)
     */
    public void reset(int tableid, String tableAlias) {
        this.tableid = tableid;
        this.tableAlias = tableAlias;
    }

    public SeqScan(TransactionId tid, int tableId) {
        this(tid, tableId, Database.getCatalog().getTableName(tableId));
    }

    public void open() throws DbException, TransactionAbortedException {
        this.tuplesIterator.open();
    }


    /**
     * 返回底层HeapFile的元组描述符(TupleDesc)，其字段名已添加构造器中指定的表别名(tableAlias)前缀。
     * 当连接包含同名字段的表时，此前缀机制十分有用。别名与字段名
     * (例如："alias.fieldName")。
     *
     * @return 返回带有构造器指定表别名字段前缀的底层HeapFile元组描述符
     */
    public TupleDesc getTupleDesc() {
        // TODO:因为需要处理表别名，所以需要在这里创建一个新的TupleDesc对象，按照其指定格式进行处理
        TupleDesc oldTupleDesc = Database.getCatalog().getTupleDesc(tableid);
        // TODO:必须构造新的TupleDesc，不能影响原有的Catalog中原有的TupleDesc
        int length = oldTupleDesc.numFields();
        Type[] types = new Type[length];
        String[] fieldNames = new String[length];
        for (int i = 0; i < length; i++) {
            types[i] = oldTupleDesc.getFieldType(i);
            fieldNames[i] = tableAlias + "." + oldTupleDesc.getFieldName(i);
        }
        return new TupleDesc(types, fieldNames);
    }

    public boolean hasNext() throws TransactionAbortedException, DbException {
        return tuplesIterator.hasNext();
    }

    public Tuple next() throws NoSuchElementException, TransactionAbortedException, DbException {
        return tuplesIterator.next();
    }

    public void close() {
        tuplesIterator.close();
    }

    public void rewind() throws DbException, NoSuchElementException, TransactionAbortedException {
        tuplesIterator.rewind();
    }
}
