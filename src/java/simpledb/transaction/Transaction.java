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
     * 处理事务提交 或 中止的详细信息
     *
     * @param abort
     * @throws IOException
     */
    public void transactionComplete(boolean abort) throws IOException {

        if (started) {
            //write abort log record and rollback transaction
            if (abort) {
                Database.getLogFile().logAbort(tid); //does rollback too
            } 

            // Release locks and flush pages if needed
            Database.getBufferPool().transactionComplete(tid, !abort); // release locks

            // write commit log record
            if (!abort) {
            	Database.getLogFile().logCommit(tid);
            }

            //setting this here means we could possibly write multiple abort records -- OK?
            started = false;
        }
    }
}
