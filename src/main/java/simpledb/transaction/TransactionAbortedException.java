package simpledb.transaction;

import java.lang.Exception;

/**
 * 事务中止时引发的异常
 */
public class TransactionAbortedException extends Exception {
    private static final long serialVersionUID = 1L;

    public TransactionAbortedException() {
    }
}
