package simpledb.systemtest;

import org.junit.Before;

import simpledb.common.Database;


/**
 * 所有 SimpleDb 测试类的基类
 */
public class SimpleDbTestBase {

    /**
     * 在运行每个测试之前重置数据库
     */
    @Before
    public void setUp() throws Exception {
        Database.reset();
    }

}
