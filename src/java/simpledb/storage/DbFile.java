
package simpledb.storage;

import simpledb.common.DbException;
import simpledb.common.Catalog;
import simpledb.transaction.TransactionAbortedException;
import simpledb.transaction.TransactionId;

import java.util.*;
import java.io.*;

/**
 * 磁盘上数据库文件的接口。
 * 每个表都由一个 DbFile 表示。
 * DbFiles 可以获取页面并迭代元组。
 * 每个文件都有一个唯一的 ID，用于在 Catalog 中存储有关表的元数据。
 * DbFiles 通常通过缓冲池访问，而不是由操作员直接访问。
 */
public interface DbFile {

    /**
     * 从磁盘读取指定的页面。
     *
     * @param id 要读取的页面的 ID
     * @return 如果此文件中不存在该页面，则抛出异常
     */
    Page readPage(PageId id);

    /**
     * 将指定的页面推送到磁盘。
     *
     * @param p 要写入的页面。page.getId().pageno() 指定了该页面应被写入文件中的偏移位置。
     * @throws IOException 如果写入失败，则抛出异常
     */
    void writePage(Page p) throws IOException;

    /**
     * 代表对应事务 transaction 将指定的 Tuples 插入到文件中。
     * 此方法将在文件受影响的页面上获取锁，并且可能会阻止，直到可以获取锁。
     *
     * @param tid 执行操作的事务id
     * @param t   要添加的元组。应该更新此 Tuples 以反映它现在存储在此文件中。
     * @return 已修改的页面集合对应的 List
     * @throws DbException                 如果无法添加 Tuples，则抛出异常
     * @throws IOException                 如果无法读取 或 写入所需的文件，则抛出异常
     * @throws TransactionAbortedException 如果事务被中止，则抛出异常
     */
    List<Page> insertTuple(TransactionId tid, Tuple t)
            throws DbException, IOException, TransactionAbortedException;

    /**
     * 代表指定的事务 transaction 从文件中删除指定的元组。
     * 此方法将在文件受影响的页面上获取锁，并且可能会阻止，直到可以获取锁。
     *
     * @param tid 执行操作的事务id
     * @param t   要删除的元组。应该更新此 Tuples 以反映它不再存储在任何页面上。
     * @return 已修改的页面集合对应的 List
     * @throws DbException                 如果 Tuples 无法删除 或 不是文件的成员，则抛出异常
     * @throws IOException                 如果无法读取 或 写入所需的文件，则抛出异常
     * @throws TransactionAbortedException 如果事务被中止，则抛出异常
     */
    List<Page> deleteTuple(TransactionId tid, Tuple t)
            throws DbException, IOException, TransactionAbortedException;

    /**
     * 返回此 DbFile 中存储的所有元组的迭代器。
     * 迭代器必须使用 BufferPool.getPage，而不是 readPage 遍历页面。
     *
     * @param tid 事务id
     * @return 此 DbFile 中存储的所有 Tuples 的迭代器。
     */
    DbFileIterator iterator(TransactionId tid);

    /**
     * 返回用于在 Catalog 中标识此 DbFile 的唯一 ID。
     * 此 id 可用于通过 Catalog.getDatabaseFile 和 Catalog.getTupleDesc 查找表。
     *
     * 实现说明：
     * 您需要在某处生成此 tableid，确保每个 HeapFile 都有一个“唯一 id”，并且您始终为特定 HeapFile 返回相同的值。
     * 一个简单的实现是使用 HeapFile 底层文件绝对路径的哈希值，即 f.getAbsoluteFile().hashCode()
     *
     * @return 唯一标识此 HeapFile 的 ID。
     */
    int getId();

    /**
     * 返回存储在此 DbFile 中表的 TupleDesc。
     *
     * @return 此 DbFile 中表的 TupleDesc。
     */
    TupleDesc getTupleDesc();
}
