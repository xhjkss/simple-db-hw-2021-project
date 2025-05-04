package simpledb.transaction;

import simpledb.common.Database;

import java.io.*;

/**
 * 事务封装有关事务状态的信息并管理事务提交 或 中止
 */
public class Transaction {
    private final TransactionId tid;
    volatile boolean started = false;

    public Transaction() {
        tid = new TransactionId();
    }

    /**
     * 启动事务运行
     */
    public void start() {
        started = true;
        try {
            Database.getLogFile().logXactionBegin(tid);
        } catch (IOException e) {
            e.printStackTrace();
        }
    }

    public TransactionId getId() {
        return tid;
    }

    /**
     * 提交事务
     *
     * @throws IOException
     */
    public void commit() throws IOException {
        transactionComplete(false);
    }

    /**
     * 中止事务
     *
     * @throws IOException
     */
    public void abort() throws IOException {
        transactionComplete(true);
    }

    /**
     * 处理事务提交 或 事务中止
     *
     * @param abort
     * @throws IOException
     */
    public void transactionComplete(boolean abort) throws IOException {
        if (started) {
            // 写入中止日志记录并回滚事务
            if (abort) {
                // 同时执行回滚操作
                Database.getLogFile().logAbort(tid);
            }

            // 释放锁并在需要时刷新页面
            Database.getBufferPool().transactionComplete(tid, !abort);

            // 写入提交日志记录
            if (!abort) {
            	Database.getLogFile().logCommit(tid);
            }

            // 在这里设置意味着我们可能会写入多个中止记录 -- 可以吗？
            started = false;
        }
    }
}
