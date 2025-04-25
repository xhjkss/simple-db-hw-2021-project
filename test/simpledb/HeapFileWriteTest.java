package simpledb;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import static org.junit.Assert.*;

import junit.framework.JUnit4TestAdapter;
import simpledb.common.Database;
import simpledb.common.Utility;
import simpledb.execution.Join;
import simpledb.storage.*;
import simpledb.systemtest.SystemTestUtil;
import simpledb.transaction.TransactionId;

import java.util.Arrays;

public class HeapFileWriteTest extends TestUtil.CreateHeapFile {
    private TransactionId tid;

    /**
     * 为每个单元测试设置初始资源。
     */
    @Before
    public void setUp() throws Exception {
        super.setUp();
        tid = new TransactionId();
    }

    @After
    public void tearDown() {
        Database.getBufferPool().transactionComplete(tid);
    }

    /**
     * {@link HeapFile#insertTuple(TransactionId tid, Tuple t)} 的单元测试
     */
    @Test
    public void addTuple() throws Exception {
        // 我们应该能够在一个空页面上添加 504 个元组。
        for (int i = 0; i < 504; ++i) {
            empty.insertTuple(tid, Utility.getHeapTuple(i, 2));
            assertEquals(1, empty.numPages());
        }

        // 接下来的 512 个新增内容应该位于新页面上
        for (int i = 0; i < 504; ++i) {
            empty.insertTuple(tid, Utility.getHeapTuple(i, 2));
            assertEquals(2, empty.numPages());
        }

        // and one more, just for fun...
        empty.insertTuple(tid, Utility.getHeapTuple(0, 2));
        assertEquals(3, empty.numPages());
    }

    @Test
    public void testAlternateEmptyAndFullPagesThenIterate() throws Exception {
        // 创建堆文件/表
        HeapFile smallFile = SystemTestUtil.createRandomHeapFile(2, 3, null,
                null);
        // 获取表ID
        int tableId = smallFile.getId();
        int tdSize = 8;
        int numTuples = (BufferPool.getPageSize() * 8) / (tdSize * 8 + 1);
        int headerSize = (int) Math.ceil(numTuples / 8.0);
        // 保持全部为零，使整个页面为空
        byte[] empty = new byte[numTuples * 8 + headerSize];
        byte[] full = new byte[numTuples * 8 + headerSize];
        // 由于所有位均被标记为已使用，因此每个元组都应被占用，且所有值都应设为-1
        Arrays.fill(full, (byte) 0xFFFFFFFF);

        /**
         * 前两页和第四页为空，应当跳过，但仍需继续读取第三页和第五页。
         * 提示：在HeapFile迭代器中，当分配完下一个HeapPage的迭代器并检查其是否为空（hasNext()）后，可以观察到这一行为，确保迭代器会持续移动到下一页直至最后一页。
         */
        smallFile.writePage(new HeapPage(new HeapPageId(tableId, 0), empty));
        smallFile.writePage(new HeapPage(new HeapPageId(tableId, 1), empty));
        smallFile.writePage(new HeapPage(new HeapPageId(tableId, 2), full));
        smallFile.writePage(new HeapPage(new HeapPageId(tableId, 3), empty));
        smallFile.writePage(new HeapPage(new HeapPageId(tableId, 4), full));
        DbFileIterator it = smallFile.iterator(tid);
        it.open();
        int count = 0;
        while (it.hasNext()) {
            Tuple t = it.next();
            assertNotNull(t);
            count += 1;
        }
        // 由于我们有两个完整的数据页，因此应当能查看到全部 2 * numTuples 条记录。
        assertEquals(2 * numTuples, count);
        it.close();
    }

    /**
     * JUnit suite target
     */
    public static junit.framework.Test suite() {
        return new JUnit4TestAdapter(HeapFileWriteTest.class);
    }
}

