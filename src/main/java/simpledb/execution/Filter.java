package simpledb.execution;

import simpledb.storage.TupleIterator;
import simpledb.transaction.TransactionAbortedException;
import simpledb.common.DbException;
import simpledb.storage.Tuple;
import simpledb.storage.TupleDesc;

import java.util.*;

/**
 * Filter（筛选器）是实现关系选择操作的运算符。
 */
public class Filter extends Operator {

    private static final long serialVersionUID = 1L;

    /**
     * 用于过滤元组的谓词(predicate)
     */
    private Predicate predicate;

    /**
     * 用于读取待过滤元组的子运算符
     */
    private OpIterator child;

    /**
     * 缓存过滤结果
     */
    private TupleIterator tupleIterator;

    /**
     * 构造函数接收一个待应用的谓词(predicate)和一个用于读取待过滤元组的子运算符(child operator)。
     *
     * @param p     用于过滤元组的谓词
     * @param child 子运算符
     */
    public Filter(Predicate p, OpIterator child) {
        this.predicate = p;
        this.child = child;
    }

    public Predicate getPredicate() {
        return predicate;
    }

    public TupleDesc getTupleDesc() {
        return child.getTupleDesc();
    }

    public void open() throws DbException, NoSuchElementException, TransactionAbortedException {
        super.open();
        child.open();
        if (tupleIterator == null) {
            synchronized (this) {
                if (tupleIterator == null) {
                    ArrayList<Tuple> tuples = new ArrayList<>();
                    while (child.hasNext()) {
                        Tuple tuple = child.next();
                        if (predicate.filter(tuple)) {
                            tuples.add(tuple);
                        }
                    }
                    tupleIterator = new TupleIterator(getTupleDesc(), tuples);
                }
            }
        }
        tupleIterator.open();
    }

    public void close() {
        super.close();
        child.close();
        tupleIterator.close();
    }

    public void rewind() throws DbException, TransactionAbortedException {
        child.rewind();
        tupleIterator.rewind();
    }

    /**
     * 实现AbstractDbIterator.readNext方法。
     * 遍历子运算符返回的元组，应用谓词(predicate)进行过滤，并返回通过谓词条件的元组（即Predicate.filter()返回true的元组）
     *
     * @return 通过过滤的下一个元组，若无更多元组则返回null
     * @see Predicate#filter
     */
    protected Tuple fetchNext() throws NoSuchElementException, TransactionAbortedException, DbException {
        return tupleIterator.hasNext() ? tupleIterator.next() : null;
    }

    @Override
    public OpIterator[] getChildren() {
        return new OpIterator[]{child};
    }

    @Override
    public void setChildren(OpIterator[] children) {
        this.child = children[0];
    }

}
