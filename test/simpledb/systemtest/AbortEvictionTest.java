package simpledb.systemtest;

import static org.junit.Assert.*;

import java.io.IOException;
import java.util.Collections;

import org.junit.Test;

import simpledb.common.Database;
import simpledb.common.DbException;
import simpledb.common.Utility;
import simpledb.execution.Insert;
import simpledb.execution.SeqScan;
import simpledb.storage.*;
import simpledb.transaction.Transaction;
import simpledb.transaction.TransactionAbortedException;

public class AbortEvictionTest extends SimpleDbTestBase {
    // 注意：这是EvictTest方法的直接复制，
    // 但是当运行AbortEvictionTest时自动评分器不一定会有EvictTest，
    // 所以我们不能直接调用EvictTest方法
    public static void insertRow(HeapFile f, Transaction t) throws DbException,
            TransactionAbortedException {
        // 创建一行要插入的数据
        TupleDesc twoIntColumns = Utility.getTupleDesc(2);
        Tuple value = new Tuple(twoIntColumns);
        value.setField(0, new IntField(-42));
        value.setField(1, new IntField(-43));
        TupleIterator insertRow = new TupleIterator(Utility.getTupleDesc(2), Collections.singletonList(value));

        // 插入该行
        Insert insert = new Insert(t.getId(), insertRow, f.getId());
        insert.open();
        Tuple result = insert.next();
        assertEquals(SystemTestUtil.SINGLE_INT_DESCRIPTOR, result.getTupleDesc());
        assertEquals(1, ((IntField) result.getField(0)).getValue());
        assertFalse(insert.hasNext());
        insert.close();
    }

    // 注意：这是EvictTest方法的直接复制，
    // 但是当运行AbortEvictionTest时自动评分器不一定会有EvictTest，
    // 所以我们不能直接调用EvictTest方法
    public static boolean findMagicTuple(HeapFile f, Transaction t)
            throws DbException, TransactionAbortedException {
        SeqScan ss = new SeqScan(t.getId(), f.getId(), "");
        boolean found = false;
        ss.open();
        while (ss.hasNext()) {
            Tuple v = ss.next();
            int v0 = ((IntField) v.getField(0)).getValue();
            int v1 = ((IntField) v.getField(1)).getValue();
            if (v0 == -42 && v1 == -43) {
                assertFalse(found);
                found = true;
            }
        }
        ss.close();
        return found;
    }

    /**
     * 中止一个事务并确保其影响确实被撤销。
     * 这要求脏页面<em>不能</em>被刷新到磁盘。
     */
    @Test
    public void testDoNotEvictDirtyPages()
            throws IOException, DbException, TransactionAbortedException {
        // 分配一个包含约10页数据的文件
        HeapFile f = SystemTestUtil.createRandomHeapFile(2, 512 * 10, null, null);
        Database.resetBufferPool(2);

        // 开始事务
        Transaction t = new Transaction();
        t.start();

        // 插入一个新行
        AbortEvictionTest.insertRow(f, t);

        // 元组必须存在于表中
        boolean found = AbortEvictionTest.findMagicTuple(f, t);
        assertTrue(found);
        // 事务中止
        t.transactionComplete(true);

        // 第二个事务不应该找到这个元组
        t = new Transaction();
        t.start();
        found = AbortEvictionTest.findMagicTuple(f, t);
        assertFalse(found);
        t.commit();
    }

    /**
     * Make test compatible with older version of ant.
     */
    public static junit.framework.Test suite() {
        return new junit.framework.JUnit4TestAdapter(AbortEvictionTest.class);
    }
}
