package simpledb.common;

import java.lang.Exception;

/**
 * 通用的数据库异常类
 */
public class DbException extends Exception {
    private static final long serialVersionUID = 1L;

    public DbException(String s) {
        super(s);
    }
}
