package simpledb.storage;

import simpledb.common.DbException;
import simpledb.transaction.TransactionAbortedException;

import java.util.NoSuchElementException;

/**
 * 抽象的 DbFileIterator，这里主要实现 hasNext() 和 next() 方法逻辑
 */
public abstract class AbstractDbFileIterator implements DbFileIterator {

    public boolean hasNext() throws DbException, TransactionAbortedException {
        if (next == null) next = readNext();
        return next != null;
    }

    public Tuple next() throws DbException, TransactionAbortedException,
            NoSuchElementException {
        if (next == null) {
            next = readNext();
            if (next == null) throw new NoSuchElementException();
        }

        Tuple result = next;
        next = null;
        return result;
    }

    /**
     * 如果子类覆盖了 this，它们应该调用 super.close()
     */
    public void close() {
        // 确保将来对 next() 的调用将失败
        next = null;
    }

    /**
     * 从底层源读取下一个 Tuple
     *
     * @return 迭代器中的下一个 Tuple，如果迭代完成，则为 null
     * @throws DbException
     * @throws TransactionAbortedException
     */
    protected abstract Tuple readNext() throws DbException, TransactionAbortedException;

    private Tuple next = null;
}
