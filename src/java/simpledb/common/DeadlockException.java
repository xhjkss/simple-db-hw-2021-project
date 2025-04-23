package simpledb.common;

import java.lang.Exception;


/**
 * 发生死锁时引发的异常
 */
public class DeadlockException extends Exception {
    private static final long serialVersionUID = 1L;

    public DeadlockException() {
    }
}
