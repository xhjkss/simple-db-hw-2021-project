package simpledb.storage;

import simpledb.common.Database;
import simpledb.common.Permissions;
import simpledb.common.DbException;
import simpledb.common.DeadlockException;
import simpledb.transaction.TransactionAbortedException;
import simpledb.transaction.TransactionId;

import java.io.*;

import java.util.HashMap;
import java.util.concurrent.ConcurrentHashMap;

/**
 * BufferPool 管理从磁盘向内存中读取和写入页面的操作。
 * AccessMethod 访问方法会调用它以检索页面，并从适当的位置获取页面。
 * BufferPool 还负责锁定相关页面。比如，当事务获取页面时，BufferPool 会检查该事务是否具有读取 或 写入页面的适当锁。
 *
 * @Threadsafe 所有字段均为最终字段
 */
public class BufferPool {

    /**
     * 每页的字节数，包括标头
     */
    private static final int DEFAULT_PAGE_SIZE = 4096;

    /**
     * 传递给构造函数的默认页数。这会被其他类使用。
     * BufferPool 应改用构造函数的 numPages 参数。
     */
    public static final int DEFAULT_PAGES = 50;

    /**
     * 一个页面的字节数
     * TODO: 个人认为BufferPool应该设置为单例对象，因为多添加了pageSize变量，说明pageSize应该因不同BufferPool实例而异，但是pageSize却设置为了静态变量
     */
    private static int pageSize = DEFAULT_PAGE_SIZE;

    /**
     * 缓冲池中允许的最大页面数
     */
    public final int numPages;

    /**
     * 缓冲池中存储页面的哈希表
     */
    private HashMap<PageId, Page> pid2page;

    /**
     * 创建一个 BufferPool，最多可缓存 numPages 页。
     *
     * @param numPages 此缓冲池中的最大页数。
     */
    public BufferPool(int numPages) {
        this.numPages = numPages;
        this.pid2page = new HashMap<>(numPages);
    }

    public static int getPageSize() {
        return pageSize;
    }

    // THIS FUNCTION SHOULD ONLY BE USED FOR TESTING!!
    public static void setPageSize(int pageSize) {
        BufferPool.pageSize = pageSize;
    }

    // THIS FUNCTION SHOULD ONLY BE USED FOR TESTING!!
    public static void resetPageSize() {
        BufferPool.pageSize = DEFAULT_PAGE_SIZE;
    }

    /**
     * 检索具有关联权限的指定页面。将获取一个锁，如果该锁被另一个事务持有，则可能会阻塞。
     * 获取页面时需要通过缓冲池，优先从缓冲池中查找检索所需页面，否则从磁盘进行加载。
     * 如果缓冲池存在对应页面，则应返回该页面。如果不存在，则应将其添加到缓冲池中并返回。
     * 如果缓冲池中的空间不足，则应逐出一个页面，并在其位置添加新页面。
     *
     * @param tid  请求页面的事务ID
     * @param pid  页面的ID
     * @param perm 页面上请求的权限
     * @return 页面
     * @throws TransactionAbortedException
     * @throws DbException
     */
    public Page getPage(TransactionId tid, PageId pid, Permissions perm) throws TransactionAbortedException, DbException {
        // todo: 目前没有使用事务和权限，之后完成事务管理部分再来完善
        // 直接命中
        if (pid2page.containsKey(pid)) {
            return pid2page.get(pid);
        } else {
            //未命中，访问磁盘加载页面并缓存
            DbFile dbFile = Database.getCatalog().getDatabaseFile(pid.getTableId());
            Page newPage =  dbFile.readPage(pid);
            addNewPage(pid, newPage);
            return newPage;
        }
    }

    /**
     * 检查页面是否在缓冲池中
     *
     * @param pid
     * @return
     */
    public boolean checkPage(PageId pid) {
        return pid2page.containsKey(pid);
    }

    /**
     * 添加新页面到缓冲池中
     *
     * @param pid
     * @param newPage
     */
    private void addNewPage(PageId pid, Page newPage) {
        pid2page.put(pid, newPage);
        // 如果超出了最大的缓存页数量
        if (pid2page.size() > numPages) {
            // todo: 目前没有实现页面替换策略，之后完善
        }
    }

    /**
     * 解除页面上的锁。调用此函数非常危险，并且可能会导致错误的行为。
     *
     * @param tid 请求解锁的事务ID
     * @param pid 要解锁的页面ID
     */
    public void unsafeReleasePage(TransactionId tid, PageId pid) {
        // some code goes here
        // not necessary for lab1|lab2
    }

    /**
     * 释放与给定事务关联的所有锁。
     *
     * @param tid 请求解锁事务ID
     */
    public void transactionComplete(TransactionId tid) {
        // some code goes here
        // not necessary for lab1|lab2
    }

    /**
     * 如果指定的事务在指定页面上有锁，则返回 true
     *
     * @param tid 事务id
     * @param pid 页面id
     * @return
     */
    public boolean holdsLock(TransactionId tid, PageId pid) {
        // some code goes here
        // not necessary for lab1|lab2
        return false;
    }


    /**
     * 提交或中止给定事务，释放与事务关联的所有锁。
     *
     * @param tid    请求解锁的事务ID
     * @param commit 一个标志，指示我们应该提交还是中止
     */
    public void transactionComplete(TransactionId tid, boolean commit) {
        // some code goes here
        // not necessary for lab1|lab2
    }

    /**
     * 代表事务 tid 向指定的表添加元组。
     * 将在元组添加到的页面和任何其他更新的页面上获取写入锁（lab2 不需要锁获取）。如果无法获取锁，则可能会阻塞。
     * 通过调用其 markDirty 位，将作弄脏的任何页面标记为脏页面，并将已弄脏的任何页面的版本添加到缓存中（替换这些页面的任何现有版本），以便将来的请求看到最新的页面。
     *
     * @param tid     添加元组的事务ID
     * @param tableId 要将元组添加到的表ID
     * @param t       要添加的元组
     * @throws DbException
     * @throws IOException
     * @throws TransactionAbortedException
     */
    public void insertTuple(TransactionId tid, int tableId, Tuple t) throws DbException, IOException, TransactionAbortedException {
        // todo: 目前没有实现事务和权限，之后完成事务管理部分再来完善
        // 先获取对应表的数据库文件
        DbFile databaseFile = Database.getCatalog().getDatabaseFile(tableId);
        // 调用数据库文件的插入元组方法
        databaseFile.insertTuple(tid, t);
    }

    /**
     * 从缓冲池中删除指定的 Tuple。
     * 将在 Tuple 从中删除的页面和更新的任何其他页面上获取写锁。如果无法获取锁，则可能会阻塞。
     * 通过调用其 markDirty 位，将作弄脏的任何页面标记为脏页面，并将已弄脏的任何页面的版本添加到缓存中（替换这些页面的任何现有版本），以便将来的请求看到最新的页面。
     *
     * @param tid 删除 Tuple 的事务ID
     * @param t   要删除的元组
     * @throws DbException
     * @throws IOException
     * @throws TransactionAbortedException
     */
    public void deleteTuple(TransactionId tid, Tuple t) throws DbException, IOException, TransactionAbortedException {
        // todo: 目前没有实现事务和权限，之后完成事务管理部分再来完善
        // 先获取对应表的数据库文件
        DbFile databaseFile = Database.getCatalog().getDatabaseFile(t.getRecordId().getPageId().getTableId());
        // 调用数据库文件的删除元组方法
        databaseFile.deleteTuple(tid, t);
    }

    /**
     * 将所有脏页刷新到磁盘。
     * 注意：使用这个例程时要小心，它会将脏数据写入磁盘，因此如果在 NO STEAL 模式下运行，则会破坏 simpledb。
     *
     * @throws IOException
     */
    public synchronized void flushAllPages() throws IOException {
        // some code goes here
        // not necessary for lab1

    }

    /**
     * 从缓冲池中删除特定的页面。
     * 恢复管理器需要确保缓冲池不会在其缓存中保留回滚页面。
     * 也被 B+ 树文件用于确保从缓存中删除已删除的页面，以便可以安全地重复使用它们
     *
     * @param pid 待删除页面的ID
     */
    public synchronized void discardPage(PageId pid) {
        // some code goes here
        // not necessary for lab1
    }

    /**
     * 将特定页面刷新到磁盘
     *
     * @param pid 指示要刷新页面的ID
     * @throws IOException
     */
    private synchronized void flushPage(PageId pid) throws IOException {
        // some code goes here
        // not necessary for lab1
    }

    /**
     * 将指定事务的所有页面写入磁盘。
     *
     * @param tid 事务ID
     * @throws IOException
     */
    public synchronized void flushPages(TransactionId tid) throws IOException {
        // some code goes here
        // not necessary for lab1|lab2
    }

    /**
     * 放弃缓冲池中的页面，将页面刷新到磁盘，以确保在磁盘上更新脏页。
     *
     * @throws DbException
     */
    private synchronized void evictPage() throws DbException {
        // some code goes here
        // not necessary for lab1
    }

}
