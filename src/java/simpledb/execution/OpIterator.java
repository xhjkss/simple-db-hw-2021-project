package simpledb.execution;

import simpledb.transaction.TransactionAbortedException;
import simpledb.common.DbException;
import simpledb.storage.Tuple;
import simpledb.storage.TupleDesc;

import java.io.Serializable;
import java.util.*;

/**
 * OpIterator 是所有 SimpleDB 算子(select，insert，delete，update等)都应该实现的迭代器接口。
 * 如果迭代器未打开，则所有方法都不应工作，并且应引发 IllegalStateException。
 * 除了任何资源分配 或 取消分配之外，open 方法还应调用任何子迭代器 open 方法。
 * 而在 close 方法中，迭代器应调用其子级的 close 方法。
 */
public interface OpIterator extends Serializable {

    /**
     * 打开迭代器。这必须在任何其他方法之前调用。
     *
     * @throws DbException                 当打开或访问数据库时出现问题
     * @throws TransactionAbortedException
     */
    void open() throws DbException, TransactionAbortedException;

    /**
     * 如果迭代器具有更多元组，则返回 true。
     *
     * @return 迭代器下一个元组
     * @throws DbException
     * @throws TransactionAbortedException
     */
    boolean hasNext() throws DbException, TransactionAbortedException;

    /**
     * 返回 operator 的下一个 Tuples（通常通过读取子 operator 或 access 方法来实现）。
     *
     * @return 迭代中的下一个元组
     * @throws DbException
     * @throws TransactionAbortedException 如果没有更多的 Tuples，则抛出该异常
     * @throws NoSuchElementException      如果尚未打开迭代器，则抛出该异常
     */
    Tuple next() throws DbException, TransactionAbortedException, NoSuchElementException;

    /**
     * 将迭代器重置为 start
     *
     * @throws DbException                 当不支持倒回时，抛出该异常
     * @throws TransactionAbortedException 如果尚未打开迭代器，则抛出该异常
     */
    void rewind() throws DbException, TransactionAbortedException;

    /**
     * 返回与此 OpIterator 关联的 TupleDesc。
     *
     * @return 此 OpIterator 关联的 TupleDesc
     */
    TupleDesc getTupleDesc();

    /**
     * 关闭迭代器。当迭代器关闭时，调用 next（）、hasNext（） 或 rewind（） 应该会失败，并引发 IllegalStateException
     */
    void close();

}
