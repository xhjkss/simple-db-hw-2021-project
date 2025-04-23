package simpledb.storage;

import simpledb.common.DbException;
import simpledb.transaction.TransactionAbortedException;

import java.util.*;

/**
 * DbFileIterator 是所有 SimpleDB 中 DbFile 都应该实现的迭代器接口
 */
public interface DbFileIterator {
    /**
     * 打开迭代器
     *
     * @throws DbException                 当打开 或 访问数据库时出现问题，则抛出异常
     * @throws TransactionAbortedException
     */
    void open() throws DbException, TransactionAbortedException;

    /**
     * @return 如果有更多元组可用，则为 true，如果没有更多元组或迭代器未打开，则为 false。
     * @throws DbException
     * @throws TransactionAbortedException
     */
    boolean hasNext() throws DbException, TransactionAbortedException;

    /**
     * 从运算符获取下一个 Tuple（通常通过从子运算符 或 访问方法读取来实现）。
     *
     * @return 迭代器中的下一个元组Tuple
     * @throws DbException
     * @throws TransactionAbortedException
     * @throws NoSuchElementException      如果没有更多的 Tuples，则抛出异常
     */
    Tuple next() throws DbException, TransactionAbortedException, NoSuchElementException;

    /**
     * 将迭代器重置为 start
     *
     * @throws DbException                 当不支持倒带时，则抛出异常
     * @throws TransactionAbortedException
     */
    void rewind() throws DbException, TransactionAbortedException;

    /**
     * 关闭迭代器
     */
    void close();
}
