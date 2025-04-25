package simpledb.execution;

import simpledb.common.Database;
import simpledb.common.DbException;
import simpledb.common.Type;
import simpledb.storage.BufferPool;
import simpledb.storage.IntField;
import simpledb.storage.Tuple;
import simpledb.storage.TupleDesc;
import simpledb.transaction.TransactionAbortedException;
import simpledb.transaction.TransactionId;

import java.io.IOException;

/**
 * 将子操作符读取的元组插入构造函数中指定的tableId表
 */
public class Insert extends Operator {

    private static final long serialVersionUID = 1L;

    /**
     * 执行插入操作的事务
     */
    private TransactionId transactionId;
    /**
     * 提供待插入元组的子操作符
     */
    private OpIterator child;
    /**
     * 目标数据表ID
     */
    private int tableId;
    /**
     * 返回元组的描述符
     */
    private TupleDesc tupleDesc;
    /**
     * 计数器，记录插入的元组数量
     */
    private Integer count = 0;
    /**
     * 标志位，表示是否已经读取结果
     */
    private boolean readResult = false;

    /**
     * 构造函数
     *
     * @param t       执行插入操作的事务
     * @param child   提供待插入元组的子操作符
     * @param tableId 目标数据表ID
     * @throws DbException 当子操作符的元组描述(TupleDesc)与目标表结构不匹配时抛出
     */
    public Insert(TransactionId t, OpIterator child, int tableId) throws DbException {
        this.transactionId = t;
        this.child = child;
        this.tableId = tableId;
        this.tupleDesc = new TupleDesc(new Type[]{Type.INT_TYPE});
    }

    public TupleDesc getTupleDesc() {
        return tupleDesc;
    }

    public void open() throws DbException, TransactionAbortedException {
        super.open();
        child.open();
        count = 0;
        readResult = false;
        while (child.hasNext()) {
            try {
                Database.getBufferPool().insertTuple(transactionId, tableId, child.next());
                count++;
            } catch (IOException e) {
                throw new RuntimeException(e);
            }
        }
    }

    public void close() {
        super.close();
        child.close();
    }

    public void rewind() throws DbException, TransactionAbortedException {
        child.rewind();
        readResult = false;
    }

    /**
     * 将子操作符(child)读取的元组插入构造函数指定的tableId表中。返回一个包含插入记录数的单字段元组。
     * 插入操作应通过BufferPool执行，可通过Database.getBufferPool()获取BufferPool实例。
     * 注意：插入前无需检查特定元组是否重复。
     *
     * @return 包含插入记录数的单字段元组，若多次调用则返回null
     * @see Database#getBufferPool
     * @see BufferPool#insertTuple
     */
    protected Tuple fetchNext() throws TransactionAbortedException, DbException {
        if (readResult) return null;
        readResult = true;
        Tuple tuple = new Tuple(new TupleDesc(new Type[]{Type.INT_TYPE}));
        tuple.setField(0, new IntField(count));
        return tuple;
    }

    @Override
    public OpIterator[] getChildren() {
        return new OpIterator[]{child};
    }

    @Override
    public void setChildren(OpIterator[] children) {
        if (children.length != 1) {
            throw new IllegalArgumentException("Insert operator should have only one child");
        }
        this.child = children[0];
    }
}
