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
 * 删除操作符。该操作符从其子操作符读取元组，并将这些元组从所属的表中删除。
 */
public class Delete extends Operator {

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
     * 返回元组的描述符
     */
    private TupleDesc tupleDesc;
    /**
     * 计数器，记录删除的元组数量
     */
    private Integer count = 0;
    /**
     * 标志位，表示是否已经读取结果
     */
    private boolean readResult = false;


    /**
     * 构造函数，指定当前删除操作所属的事务及用于读取待删除元组的子操作符
     *
     * @param t     当前删除操作所属的事务
     * @param child 提供待删除元组的子操作符
     */
    public Delete(TransactionId t, OpIterator child) {
        this.transactionId = t;
        this.child = child;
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
            Tuple tuple = child.next();
            try {
                Database.getBufferPool().deleteTuple(transactionId, tuple);
                count++;
            } catch (IOException e) {
                throw new DbException("Error deleting tuple");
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
     * 从子操作符读取元组时同步执行删除操作。删除操作通过缓冲池处理
     * （可通过Database.getBufferPool()方法访问缓冲池）。
     *
     * @return 包含已删除记录数的单字段元组
     * @see Database#getBufferPool
     * @see BufferPool#deleteTuple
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
            throw new IllegalArgumentException("Delete operator should have only one child");
        }
        this.child = children[0];
    }

}
