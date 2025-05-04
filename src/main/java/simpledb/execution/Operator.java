package simpledb.execution;

import simpledb.transaction.TransactionAbortedException;
import simpledb.common.DbException;
import simpledb.storage.Tuple;
import simpledb.storage.TupleDesc;

import java.util.NoSuchElementException;


/**
 * 用于实现操作符的抽象类。它处理 <code>close</code>, <code>next</code> and <code>hasNext</code>方法。
 * 子类只需实现 <code>open</code> and <code>readNext</code> 方法。
 */
public abstract class Operator implements OpIterator {

    private static final long serialVersionUID = 1L;

    public boolean hasNext() throws DbException, TransactionAbortedException {
        if (!this.open)
            throw new IllegalStateException("Operator not yet open");

        if (next == null)
            next = fetchNext();
        return next != null;
    }

    public Tuple next() throws DbException, TransactionAbortedException,
            NoSuchElementException {
        if (next == null) {
            next = fetchNext();
            if (next == null)
                throw new NoSuchElementException();
        }

        Tuple result = next;
        next = null;
        return result;
    }

    /**
     * 返回迭代器中的下一个 Tuple，如果迭代结束则返回 null
     * Operator 使用此方法同时实现 <code>next</code> 和 <code>hasNext</code>
     *
     * @return
     * @throws DbException
     * @throws TransactionAbortedException
     */
    protected abstract Tuple fetchNext() throws DbException, TransactionAbortedException;

    /**
     * 关闭此迭代器。如果子类重写此方法，应当调用 super.close()，以确保 Operator 的内部状态保持一致。
     */
    public void close() {
        // 确保后续调用 next() 方法将会失败
        next = null;
        this.open = false;
    }

    private Tuple next = null;
    private boolean open = false;
    private int estimatedCardinality = 0;

    public void open() throws DbException, TransactionAbortedException {
        this.open = true;
    }

    /**
     * @return 返回此运算符的子 DbIterator 数组。
     * 如果只有一个子运算符，则返回单元素数组。
     * 对于连接运算符，子元素的顺序并不重要，但在多次调用间应保持一致。
     */
    public abstract OpIterator[] getChildren();

    /**
     * 设置此运算符的子运算符集合。
     * 如果运算符只有一个子运算符，则应使用children[0]。
     * 如果运算符是连接运算符，则应使用 children[0] 和 children[1]。
     *
     * @param children 要设置为该运算符子运算符的DbIterator数组
     */
    public abstract void setChildren(OpIterator[] children);

    /**
     * @return 返回此运算符输出元组的元组描述符(TupleDesc)
     */
    public abstract TupleDesc getTupleDesc();

    /**
     * @return 返回此运算符的预估基数(cardinality)。todo:仅在实验7(lab7)中使用。
     */
    public int getEstimatedCardinality() {
        return this.estimatedCardinality;
    }

    /**
     * @param card 此运算符的预估基数(cardinality)。todo:仅在实验7(lab7)中使用
     */
    public void setEstimatedCardinality(int card) {
        this.estimatedCardinality = card;
    }

}
