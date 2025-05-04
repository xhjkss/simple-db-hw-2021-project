package simpledb.systemtest;

import simpledb.common.Catalog;
import simpledb.common.Database;
import simpledb.common.DbException;
import simpledb.common.Utility;
import simpledb.execution.SeqScan;
import simpledb.storage.*;

import static org.junit.Assert.*;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Random;

import org.junit.Test;

import simpledb.transaction.TransactionAbortedException;
import simpledb.transaction.TransactionId;


/**
 * 转储表的内容。
 * args[1] 是列数。例如，如果该值为5，则 ScanTest 最终将转储 f4.0.txt 文件的内容。
 */
public class ScanTest extends SimpleDbTestBase {
    private final static Random r = new Random();

    /**
     * 测试针对指定维度表的扫描操作符。
     */
    private void validateScan(int[] columnSizes, int[] rowSizes) throws IOException, DbException, TransactionAbortedException {
        for (int columns : columnSizes) {
            for (int rows : rowSizes) {
                List<List<Integer>> tuples = new ArrayList<>();
                HeapFile f = SystemTestUtil.createRandomHeapFile(columns, rows, null, tuples);
                SystemTestUtil.matchTuples(f, tuples);
                Database.resetBufferPool(BufferPool.DEFAULT_PAGES);
            }
        }
    }

    /**
     * 扫描 1-4 列
     */
    @Test
    public void testSmall() throws IOException, DbException, TransactionAbortedException {
        int[] columnSizes = new int[]{1, 2, 3, 4};
        int[] rowSizes =
                new int[]{0, 1, 2, 511, 512, 513, 1023, 1024, 1025, 4096 + r.nextInt(4096)};
        validateScan(columnSizes, rowSizes);
    }

    /**
     * {@link SeqScan#rewind()} 的单元测试
     */
    @Test
    public void testRewind() throws IOException, DbException, TransactionAbortedException {
        List<List<Integer>> tuples = new ArrayList<>();
        HeapFile f = SystemTestUtil.createRandomHeapFile(2, 1000, null, tuples);

        TransactionId tid = new TransactionId();
        SeqScan scan = new SeqScan(tid, f.getId(), "table");
        scan.open();
        for (int i = 0; i < 100; ++i) {
            assertTrue(scan.hasNext());
            Tuple t = scan.next();
            assertEquals(tuples.get(i), SystemTestUtil.tupleToList(t));
        }

        scan.rewind();
        for (int i = 0; i < 100; ++i) {
            assertTrue(scan.hasNext());
            Tuple t = scan.next();
            assertEquals(tuples.get(i), SystemTestUtil.tupleToList(t));
        }
        scan.close();
        Database.getBufferPool().transactionComplete(tid);
    }

    /**
     * 验证缓冲池是否实际缓存了数据。
     */
    @Test
    public void testCache() throws IOException, DbException, TransactionAbortedException {
        /**
         * 统计 readPage 操作的执行次数
         */
        class InstrumentedHeapFile extends HeapFile {
            public InstrumentedHeapFile(File f, TupleDesc td) {
                super(f, td);
            }

            @Override
            public Page readPage(PageId pid) throws NoSuchElementException {
                readCount += 1;
                return super.readPage(pid);
            }

            public int readCount = 0;
        }

        // 创建数据表
        final int PAGES = 30;
        List<List<Integer>> tuples = new ArrayList<>();
        File f = SystemTestUtil.createRandomHeapFileUnopened(1, 992 * PAGES, 1000, null, tuples);
        TupleDesc td = Utility.getTupleDesc(1);
        InstrumentedHeapFile table = new InstrumentedHeapFile(f, td);
        Database.getCatalog().addTable(table, SystemTestUtil.getUUID());

        // 执行全表扫描
        SystemTestUtil.matchTuples(table, tuples);
        assertEquals(PAGES, table.readCount);
        table.readCount = 0;

        // 再次扫描表，所有数据页应已被缓存
        SystemTestUtil.matchTuples(table, tuples);
        assertEquals(0, table.readCount);
    }

    /**
     * 验证 SeqScan 的 getTupleDesc 方法是否会在字段名前添加表名 + "."前缀
     * <p>
     * {@link SeqScan#getTupleDesc()} 的单元测试
     */
    @Test
    public void testTupleDesc() throws IOException {
        List<List<Integer>> tuples = new ArrayList<>();
        HeapFile f = SystemTestUtil.createRandomHeapFile(2, 1000, null, tuples, "test");

        TransactionId tid = new TransactionId();
        String prefix = "table_alias";
        SeqScan scan = new SeqScan(tid, f.getId(), prefix);

        TupleDesc original = f.getTupleDesc();
        TupleDesc prefixed = scan.getTupleDesc();
        assertEquals(prefix, scan.getAlias());

        // Sanity check the number of fields
        assertEquals(original.numFields(), prefixed.numFields());

        // Check each field for the appropriate tableAlias. prefix
        for (int i = 0; i < original.numFields(); i++) {
            assertEquals(prefix + "." + original.getFieldName(i), prefixed.getFieldName(i));
        }
    }

    /**
     * Make test compatible with older version of ant.
     */
    public static junit.framework.Test suite() {
        return new junit.framework.JUnit4TestAdapter(ScanTest.class);
    }
}
