package simpledb.index;

import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.BlockingQueue;

import simpledb.common.Database;
import simpledb.common.Type;
import simpledb.common.Utility;
import simpledb.execution.IndexPredicate;
import simpledb.execution.Predicate.Op;
import simpledb.common.DbException;
import simpledb.storage.*;
import simpledb.transaction.TransactionAbortedException;
import simpledb.transaction.TransactionId;

/**
 * 用于测试和实现随机特性的辅助方法。
 */
public class BTreeUtility {

    public static final int MAX_RAND_VALUE = 1 << 16;

    public static List<Integer> tupleToList(Tuple tuple) {
        List<Integer> list = new ArrayList<>();
        for (int i = 0; i < tuple.getTupleDesc().numFields(); ++i) {
            int value = ((IntField) tuple.getField(i)).getValue();
            list.add(value);
        }
        return list;
    }

    /**
     * @return 返回一个只包含单个IntField字段（值为n）的元组，其RecordId为BTreePageId(1,2, BTreePageId.LEAF), 3
     */
    public static Tuple getBTreeTuple(int n) {
        Tuple tup = new Tuple(Utility.getTupleDesc(1));
        tup.setRecordId(new RecordId(new BTreePageId(1, 2, BTreePageId.LEAF), 3));
        tup.setField(0, new IntField(n));
        return tup;
    }

    /**
     * @return 返回一个包含tupdata中每个元素对应IntField的元组，其RecordId为BTreePageId(1, 2, BTreePageId.LEAF), 3
     */
    public static Tuple getBTreeTuple(int[] tupdata) {
        Tuple tup = new Tuple(Utility.getTupleDesc(tupdata.length));
        tup.setRecordId(new RecordId(new BTreePageId(1, 2, BTreePageId.LEAF), 3));
        for (int i = 0; i < tupdata.length; ++i)
            tup.setField(i, new IntField(tupdata[i]));
        return tup;
    }

    /**
     * @return 返回一个包含width个IntField字段的元组，每个字段的值都为n，其RecordId为BTreePageId(1, 2, BTreePageId.LEAF), 3
     */
    public static Tuple getBTreeTuple(List<Integer> tupdata) {
        Tuple tup = new Tuple(Utility.getTupleDesc(tupdata.size()));
        tup.setRecordId(new RecordId(new BTreePageId(1, 2, BTreePageId.LEAF), 3));
        for (int i = 0; i < tupdata.size(); ++i)
            tup.setField(i, new IntField(tupdata.get(i)));
        return tup;
    }

    /**
     * @return 返回一个包含值为n的IntField的B树条目，其RecordId为BTreePageId(1,2, BTreePageId.INTERNAL), 3
     */
    public static Tuple getBTreeTuple(int n, int width) {
        Tuple tup = new Tuple(Utility.getTupleDesc(width));
        tup.setRecordId(new RecordId(new BTreePageId(1, 2, BTreePageId.LEAF), 3));
        for (int i = 0; i < width; ++i)
            tup.setField(i, new IntField(n));
        return tup;
    }

    /**
     * @return 返回一个包含值为n的IntField的B树条目，其RecordId为BTreePageId(tableid,2, BTreePageId.INTERNAL), 3
     */
    public static BTreeEntry getBTreeEntry(int n) {
        BTreePageId leftChild = new BTreePageId(1, n, BTreePageId.LEAF);
        BTreePageId rightChild = new BTreePageId(1, n + 1, BTreePageId.LEAF);
        BTreeEntry e = new BTreeEntry(new IntField(n), leftChild, rightChild);
        e.setRecordId(new RecordId(new BTreePageId(1, 2, BTreePageId.INTERNAL), 3));
        return e;
    }

    /**
     * @return 返回一个包含值为n的IntField的B树条目，其RecordId为BTreePageId(tableid,2, BTreePageId.INTERNAL), 3
     */
    public static BTreeEntry getBTreeEntry(int n, int tableid) {
        BTreePageId leftChild = new BTreePageId(tableid, n, BTreePageId.LEAF);
        BTreePageId rightChild = new BTreePageId(tableid, n + 1, BTreePageId.LEAF);
        BTreeEntry e = new BTreeEntry(new IntField(n), leftChild, rightChild);
        e.setRecordId(new RecordId(new BTreePageId(tableid, 2, BTreePageId.INTERNAL), 3));
        return e;
    }

    /**
     * @return 一个带有IntField类型值key的B树条目，其RecordId为BTreePageId(tableid,2, BTreePageId.INTERNAL), 3
     */
    public static BTreeEntry getBTreeEntry(int n, int key, int tableid) {
        BTreePageId leftChild = new BTreePageId(tableid, n, BTreePageId.LEAF);
        BTreePageId rightChild = new BTreePageId(tableid, n + 1, BTreePageId.LEAF);
        BTreeEntry e = new BTreeEntry(new IntField(key), leftChild, rightChild);
        e.setRecordId(new RecordId(new BTreePageId(tableid, 2, BTreePageId.INTERNAL), 3));
        return e;
    }

    /**
     * @param columnSpecification 列索引和值之间的映射关系
     */
    public static BTreeFile createRandomBTreeFile(
            int columns, int rows, Map<Integer, Integer> columnSpecification,
            List<List<Integer>> tuples, int keyField)
            throws IOException, DbException, TransactionAbortedException {
        return createRandomBTreeFile(columns, rows, MAX_RAND_VALUE, columnSpecification, tuples, keyField);
    }

    /**
     * 生成一个用于测试的随机B+树文件
     *
     * @param columns             - 列数
     * @param rows                - 行数
     * @param maxValue            - 此B+树中的最大随机值
     * @param columnSpecification - 可选的列规范
     * @param tuples              - 可选的返回元组列表
     * @param keyField            - 键字段的索引
     * @return 一个BTreeFile对象
     * @throws IOException
     * @throws DbException
     * @throws TransactionAbortedException
     */
    public static BTreeFile createRandomBTreeFile(int columns, int rows,
                                                  int maxValue, Map<Integer, Integer> columnSpecification,
                                                  List<List<Integer>> tuples, int keyField)
            throws IOException, DbException, TransactionAbortedException {

        if (tuples != null) {
            tuples.clear();
        } else {
            tuples = new ArrayList<>(rows);
        }

        generateRandomTuples(columns, rows, maxValue, columnSpecification, tuples);

        // Convert the tuples list to a B+ tree file
        File hFile = File.createTempFile("table", ".dat");
        hFile.deleteOnExit();

        File bFile = File.createTempFile("table_index", ".dat");
        bFile.deleteOnExit();

        Type[] typeAr = new Type[columns];
        Arrays.fill(typeAr, Type.INT_TYPE);
        return BTreeFileEncoder.convert(tuples, hFile, bFile, BufferPool.getPageSize(),
                columns, typeAr, ',', keyField);
    }

    /**
     * 生成用于测试的随机元组集合
     *
     * @param columns             - 列数
     * @param rows                - 行数
     * @param maxValue            - 此B+树中的最大随机值
     * @param columnSpecification - 可选的列规范
     * @param tuples              - 要返回的元组列表
     */
    public static void generateRandomTuples(int columns, int rows,
                                            int maxValue, Map<Integer, Integer> columnSpecification,
                                            List<List<Integer>> tuples) {
        generateRandomTuples(columns, rows, 0, maxValue, columnSpecification, tuples);
    }

    /**
     * 生成用于测试的随机元组集合
     *
     * @param columns             - 列数
     * @param rows                - 行数
     * @param minValue            - 此B+树中的最小随机值
     * @param maxValue            - 此B+树中的最大随机值
     * @param columnSpecification - 可选的列规范
     * @param tuples              - 要返回的元组列表
     */
    public static void generateRandomTuples(int columns, int rows,
                                            int minValue, int maxValue, Map<Integer, Integer> columnSpecification,
                                            List<List<Integer>> tuples) {

        Random r = new Random();

        // Fill the tuples list with generated values
        for (int i = 0; i < rows; ++i) {
            List<Integer> tuple = new ArrayList<>(columns);
            for (int j = 0; j < columns; ++j) {
                // Generate random values, or use the column specification
                Integer columnValue = null;
                if (columnSpecification != null) columnValue = columnSpecification.get(j);
                if (columnValue == null) {
                    columnValue = r.nextInt(maxValue - minValue) + minValue;
                }
                tuple.add(columnValue);
            }
            tuples.add(tuple);
        }
    }

    /**
     * 生成用于测试的随机条目集合
     *
     * @param numKeys       - 键的数量
     * @param minKey        - 最小键值
     * @param maxKey        - 最大键值
     * @param minChildPtr   - 第一个子节点指针
     * @param childPointers - 要返回的子节点指针列表
     * @param keys          - 要返回的键列表
     */
    public static void generateRandomEntries(int numKeys, int minKey, int maxKey, int minChildPtr,
                                             List<Integer> childPointers, List<Integer> keys) {

        Random r = new Random();

        // Fill the keys and childPointers lists with generated values
        int child = minChildPtr;
        for (int i = 0; i < numKeys; ++i) {
            keys.add(r.nextInt(maxKey - minKey) + minKey);
            childPointers.add(child);
            ++child;
        }

        // one extra child pointer
        childPointers.add(child);
    }

    /**
     * 生成用于测试的随机元组集合
     *
     * @param columns - 列数
     * @param rows    - 行数
     * @param min     - 最小值
     * @param max     - 最大值
     * @return 元组列表
     */
    public static List<Tuple> generateRandomTuples(int columns, int rows, int min, int max) {
        List<List<Integer>> tuples = new ArrayList<>(rows);
        generateRandomTuples(columns, rows, min, max, null, tuples);
        List<Tuple> tupleList = new ArrayList<>();
        for (List<Integer> tup : tuples) {
            tupleList.add(getBTreeTuple(tup));
        }
        return tupleList;
    }

    /**
     * 生成用于测试的随机条目集合
     *
     * @param numKeys           - 键的数量
     * @param tableid           - 表ID
     * @param childPageCategory - 子页面类别（LEAF或INTERNAL）
     * @param minKey            - 最小键值
     * @param maxKey            - 最大键值
     * @param minChildPtr       - 第一个子节点指针
     * @return 条目列表
     */
    public static List<BTreeEntry> generateRandomEntries(int numKeys, int tableid, int childPageCategory, int minKey, int maxKey, int minChildPtr) {
        List<Integer> keys = new ArrayList<>(numKeys);
        List<Integer> childPointers = new ArrayList<>(numKeys + 1);
        generateRandomEntries(numKeys, minKey, maxKey, minChildPtr, childPointers, keys);
        Collections.sort(keys);
        List<BTreeEntry> entryList = new ArrayList<>();
        for (int i = 0; i < numKeys; ++i) {
            entryList.add(new BTreeEntry(new IntField(keys.get(i)),
                    new BTreePageId(tableid, childPointers.get(i), childPageCategory),
                    new BTreePageId(tableid, childPointers.get(i + 1), childPageCategory)));
        }
        return entryList;
    }

    /**
     * 获取具有指定整数字段数的页面可以容纳的元组数量
     *
     * @param columns - 列数
     * @return 每页可容纳的元组数
     */
    public static int getNumTuplesPerPage(int columns) {
        int bytesPerTuple = Type.INT_TYPE.getLen() * columns * 8;
        return (BufferPool.getPageSize() * 8 - 3 * BTreeLeafPage.INDEX_SIZE * 8) / (bytesPerTuple + 1);
    }

    /**
     * 创建一个用于测试的随机叶子页面
     *
     * @param pid      - 叶子页面的页面ID
     * @param columns  - 每个元组的字段数
     * @param keyField - 每个元组中键字段的索引
     * @param min      - 最小值
     * @param max      - 最大值
     * @return 叶子页面
     * @throws IOException
     */
    public static BTreeLeafPage createRandomLeafPage(BTreePageId pid, int columns, int keyField, int min, int max) throws IOException {
        int tuplesPerPage = getNumTuplesPerPage(columns);
        return createRandomLeafPage(pid, columns, keyField, tuplesPerPage, min, max);
    }

    /**
     * 创建一个用于测试的随机叶子页面
     *
     * @param pid       - 叶子页面的页面ID
     * @param columns   - 每个元组的字段数
     * @param keyField  - 每个元组中键字段的索引
     * @param numTuples - 要插入的元组数量
     * @param min       - 最小值
     * @param max       - 最大值
     * @return 叶子页面
     * @throws IOException
     */
    public static BTreeLeafPage createRandomLeafPage(BTreePageId pid, int columns, int keyField, int numTuples, int min, int max) throws IOException {
        Type[] typeAr = new Type[columns];
        Arrays.fill(typeAr, Type.INT_TYPE);
        byte[] data = BTreeFileEncoder.convertToLeafPage(BTreeUtility.generateRandomTuples(columns, numTuples, min, max),
                BufferPool.getPageSize(), columns, typeAr, keyField);
        return new BTreeLeafPage(pid, data, keyField);
    }

    /**
     * 获取具有整数键字段的页面可以容纳的条目数量
     *
     * @return 每页可容纳的条目数
     */
    public static int getNumEntriesPerPage() {
        int nentrybytes = Type.INT_TYPE.getLen() + BTreeInternalPage.INDEX_SIZE;
        // pointerbytes: one extra child pointer, parent pointer, child page category
        int internalpointerbytes = 2 * BTreeLeafPage.INDEX_SIZE + 1;
        return (BufferPool.getPageSize() * 8 - internalpointerbytes * 8 - 1) / (nentrybytes * 8 + 1);
    }

    /**
     * 创建一个用于测试的随机内部页面
     *
     * @param pid               - 内部页面的页面ID
     * @param keyField          - 每个元组中键字段的索引
     * @param childPageCategory - 子页面类别（LEAF或INTERNAL）
     * @param minKey            - 最小键值
     * @param maxKey            - 最大键值
     * @param minChildPtr       - 第一个子节点指针
     * @return 内部页面
     * @throws IOException
     */
    public static BTreeInternalPage createRandomInternalPage(BTreePageId pid, int keyField, int childPageCategory, int minKey, int maxKey, int minChildPtr) throws IOException {
        int entriesPerPage = getNumEntriesPerPage();
        return createRandomInternalPage(pid, keyField, childPageCategory, entriesPerPage, minKey, maxKey, minChildPtr);
    }

	/**
	 * 创建一个用于测试的随机内部页面
	 *
	 * @param pid               - 内部页面的页面ID
	 * @param keyField          - 每个元组中键字段的索引
	 * @param childPageCategory - 子页面类别（LEAF或INTERNAL）
	 * @param numKeys           - 要插入的键的数量
	 * @param minKey            - 最小键值
	 * @param maxKey            - 最大键值
	 * @param minChildPtr       - 第一个子节点指针
	 * @return 内部页面
	 * @throws IOException
	 */
    public static BTreeInternalPage createRandomInternalPage(BTreePageId pid, int keyField, int childPageCategory, int numKeys, int minKey, int maxKey, int minChildPtr) throws IOException {
        byte[] data = BTreeFileEncoder.convertToInternalPage(BTreeUtility.generateRandomEntries(numKeys, pid.getTableId(), childPageCategory, minKey, maxKey, minChildPtr),
                BufferPool.getPageSize(), Type.INT_TYPE, childPageCategory);
        return new BTreeInternalPage(pid, data, keyField);
    }

    /**
     * 创建一个*非*随机的B+树文件用于测试
     *
     * @param columns             - 列数
     * @param rows                - 行数
     * @param columnSpecification - 可选的列规范
     * @param tuples              - 可选的要返回的元组列表
     * @param keyField            - 键字段的索引
     * @return 一个BTreeFile对象
     * @throws IOException
     * @throws DbException
     * @throws TransactionAbortedException
     */
    public static BTreeFile createBTreeFile(int columns, int rows,
                                            Map<Integer, Integer> columnSpecification,
                                            List<List<Integer>> tuples, int keyField)
            throws IOException, DbException, TransactionAbortedException {
        if (tuples != null) {
            tuples.clear();
        } else {
            tuples = new ArrayList<>(rows);
        }

        // Fill the tuples list with generated values
        for (int i = 0; i < rows; ++i) {
            List<Integer> tuple = new ArrayList<>(columns);
            for (int j = 0; j < columns; ++j) {
                // Generate values, or use the column specification
                Integer columnValue = null;
                if (columnSpecification != null) columnValue = columnSpecification.get(j);
                if (columnValue == null) {
                    columnValue = (i + 1) * (j + 1);
                }
                tuple.add(columnValue);
            }
            tuples.add(tuple);
        }

        // Convert the tuples list to a B+ tree file
        File hFile = File.createTempFile("table", ".dat");
        hFile.deleteOnExit();

        File bFile = File.createTempFile("table_index", ".dat");
        bFile.deleteOnExit();

        Type[] typeAr = new Type[columns];
        Arrays.fill(typeAr, Type.INT_TYPE);
        return BTreeFileEncoder.convert(tuples, hFile, bFile, BufferPool.getPageSize(),
                columns, typeAr, ',', keyField);
    }

    /**
     * 打开一个BTreeFile并将其添加到目录中
     *
     * @param cols     表中的列数
     * @param f        存储表的文件位置
     * @param keyField B+树的索引字段
     * @return 打开的表
     */
    public static BTreeFile openBTreeFile(int cols, File f, int keyField) {
        // create the BTreeFile and add it to the catalog
        TupleDesc td = Utility.getTupleDesc(cols);
        BTreeFile bf = new BTreeFile(f, keyField, td);
        Database.getCatalog().addTable(bf, UUID.randomUUID().toString());
        return bf;
    }

    public static BTreeFile openBTreeFile(int cols, String colPrefix, File f, int keyField) {
        // create the BTreeFile and add it to the catalog
        TupleDesc td = Utility.getTupleDesc(cols, colPrefix);
        BTreeFile bf = new BTreeFile(f, keyField, td);
        Database.getCatalog().addTable(bf, UUID.randomUUID().toString());
        return bf;
    }

    /**
     * 一个实用方法，用于创建一个没有数据的新BTreeFile，假设路径不存在。如果路径存在，文件将被覆盖。
	 * 新表将被添加到目录中，具有指定数量的IntField类型的列，并在keyField上建立索引。
     */
    public static BTreeFile createEmptyBTreeFile(String path, int cols, int keyField)
            throws IOException {
        File f = new File(path);
        // touch the file
        FileOutputStream fos = new FileOutputStream(f);
        fos.write(new byte[0]);
        fos.close();

        return openBTreeFile(cols, f, keyField);
    }

    /**
     * 一个实用方法，用于创建一个具有指定页面数量的空BTreeFile，假设路径不存在。如果路径存在，文件将被覆盖。
	 * 新表将被添加到目录中，具有指定数量的IntField类型的列，并在keyField上建立索引。
     */
    public static BTreeFile createEmptyBTreeFile(String path, int cols, int keyField, int pages)
            throws IOException {
        File f = new File(path);
        BufferedOutputStream bw = new BufferedOutputStream(
                new FileOutputStream(f, true));
        byte[] emptyRootPtrData = BTreeRootPtrPage.createEmptyPageData();
        byte[] emptyPageData = BTreePage.createEmptyPageData();
        bw.write(emptyRootPtrData);
        for (int i = 0; i < pages; ++i) {
            bw.write(emptyPageData);
        }
        bw.close();

        return openBTreeFile(cols, f, keyField);
    }

    /**
     * 辅助类，在新线程中尝试插入元组
     *
     * @return 启动后将尝试执行插入操作的线程句柄
     */
    public static class BTreeWriter extends Thread {

        final TransactionId tid;
        final BTreeFile bf;
        final int item;
        final int count;
        boolean success;
        Exception error;
        final Object slock;
        final Object elock;

        /**
         * @param tid   执行插入操作的事务ID
         * @param bf    要插入元组的B+树文件
         * @param item  要插入元组的键值
         * @param count 要插入元组的次数
         */
        public BTreeWriter(TransactionId tid, BTreeFile bf, int item, int count) {
            this.tid = tid;
            this.bf = bf;
            this.item = item;
            this.count = count;
            this.success = false;
            this.error = null;
            this.slock = new Object();
            this.elock = new Object();
        }

        public void run() {
            try {
                int c = 0;
                while (c < count) {
                    Tuple t = BTreeUtility.getBTreeTuple(item, 2);
                    Database.getBufferPool().insertTuple(tid, bf.getId(), t);

                    IndexPredicate ipred = new IndexPredicate(Op.EQUALS, t.getField(bf.keyField()));
                    DbFileIterator it = bf.indexIterator(tid, ipred);
                    it.open();
                    c = 0;
                    while (it.hasNext()) {
                        it.next();
                        c++;
                    }
                    it.close();
                }
                synchronized (slock) {
                    success = true;
                }
            } catch (Exception e) {
                e.printStackTrace();
                synchronized (elock) {
                    error = e;
                }

                Database.getBufferPool().transactionComplete(tid, false);
            }
        }

        /**
         * @return 如果我们成功插入了元组则返回true
         */
        public boolean succeeded() {
            synchronized (slock) {
                return success;
            }
        }

        /**
         * @return 如果在插入元组时发生异常则返回该异常实例；否则返回null
         */
        public Exception getError() {
            synchronized (elock) {
                return error;
            }
        }
    }

    /**
     * 辅助类，在新线程中搜索元组
     *
     * @return 启动后将尝试搜索元组的线程句柄
     */
    static class BTreeReader extends Thread {

        final TransactionId tid;
        final BTreeFile bf;
        final Field f;
        final int count;
        boolean found;
        Exception error;
        final Object slock;
        final Object elock;

        /**
         * @param tid   代表要搜索元组的事务ID
         * @param bf    包含要搜索元组的B+树文件
         * @param f     要搜索的字段
         * @param count 要搜索的元组数量
         */
        public BTreeReader(TransactionId tid, BTreeFile bf, Field f, int count) {
            this.tid = tid;
            this.bf = bf;
            this.f = f;
            this.count = count;
            this.found = false;
            this.error = null;
            this.slock = new Object();
            this.elock = new Object();
        }

        public void run() {
            try {
                while (true) {
                    IndexPredicate ipred = new IndexPredicate(Op.EQUALS, f);
                    DbFileIterator it = bf.indexIterator(tid, ipred);
                    it.open();
                    int c = 0;
                    while (it.hasNext()) {
                        it.next();
                        c++;
                    }
                    it.close();
                    if (c >= count) {
                        synchronized (slock) {
                            found = true;
                        }
                    }
                }

            } catch (Exception e) {
                e.printStackTrace();
                synchronized (elock) {
                    error = e;
                }

                Database.getBufferPool().transactionComplete(tid, false);
            }
        }

        /**
         * @return 如果我们成功找到了元组则返回true
         */
        public boolean found() {
            synchronized (slock) {
                return found;
            }
        }

        /**
         * @return 如果在搜索元组时发生异常则返回该异常实例；否则返回null
         */
        public Exception getError() {
            synchronized (elock) {
                return error;
            }
        }
    }

    /**
     * 辅助类，在新线程中尝试插入元组
     *
     * @return 启动后将尝试执行插入操作的线程句柄
     */
    public static class BTreeInserter extends Thread {

        TransactionId tid;
        BTreeFile bf;
        int[] tupdata;
        BlockingQueue<List<Integer>> insertedTuples;
        boolean success;
        Exception error;
        Object slock;
        Object elock;

        /**
         * @param bf             要插入元组的B+树文件
         * @param tupdata        要插入的元组数据
         * @param insertedTuples 成功插入的元组列表
         */
        public BTreeInserter(BTreeFile bf, int[] tupdata, BlockingQueue<List<Integer>> insertedTuples) {
            init(bf, tupdata, insertedTuples);
        }

        public void run() {
            try {
                Tuple t = BTreeUtility.getBTreeTuple(tupdata);
                Database.getBufferPool().insertTuple(tid, bf.getId(), t);
                Database.getBufferPool().transactionComplete(tid);
                List<Integer> tuple = tupleToList(t);
                insertedTuples.put(tuple);
                synchronized (slock) {
                    success = true;
                }
            } catch (Exception e) {
                if (!(e instanceof TransactionAbortedException)) {
                    e.printStackTrace();
                }
                synchronized (elock) {
                    error = e;
                }

                Database.getBufferPool().transactionComplete(tid, false);
            }
        }

        private void init(BTreeFile bf, int[] tupdata, BlockingQueue<List<Integer>> insertedTuples) {
            this.tid = new TransactionId();
            this.bf = bf;
            this.tupdata = tupdata;
            this.insertedTuples = insertedTuples;
            this.success = false;
            this.error = null;
            this.slock = new Object();
            this.elock = new Object();
        }

        public void rerun(BTreeFile bf, int[] tupdata, BlockingQueue<List<Integer>> insertedTuples) {
            init(bf, tupdata, insertedTuples);
            run();
        }

        /**
         * @return 如果我们成功插入了元组则返回true
         */
        public boolean succeeded() {
            synchronized (slock) {
                return success;
            }
        }

        /**
         * @return 如果在插入元组时发生异常则返回该异常实例；否则返回null
         */
        public Exception getError() {
            synchronized (elock) {
                return error;
            }
        }
    }

    /**
     * 辅助类，在新线程中尝试删除元组
     *
     * @return 启动后将尝试执行删除操作的线程句柄
     */
    public static class BTreeDeleter extends Thread {

        TransactionId tid;
        BTreeFile bf;
        BlockingQueue<List<Integer>> insertedTuples;
        List<Integer> tuple;
        boolean success;
        Exception error;
        Object slock;
        Object elock;

        /**
         * @param bf             要从中删除元组的B+树文件
         * @param insertedTuples 要删除的元组列表
         */
        public BTreeDeleter(BTreeFile bf, BlockingQueue<List<Integer>> insertedTuples) {
            init(bf, insertedTuples);
        }

        public void run() {
            try {
                tuple = insertedTuples.take();
                if (bf.getTupleDesc().numFields() != tuple.size()) {
                    throw new DbException("tuple desc mismatch");
                }
                IntField key = new IntField(tuple.get(bf.keyField()));
                IndexPredicate ipred = new IndexPredicate(Op.EQUALS, key);
                DbFileIterator it = bf.indexIterator(tid, ipred);
                it.open();
                while (it.hasNext()) {
                    Tuple t = it.next();
                    if (tupleToList(t).equals(tuple)) {
                        Database.getBufferPool().deleteTuple(tid, t);
                        break;
                    }
                }
                it.close();
                Database.getBufferPool().transactionComplete(tid);
                synchronized (slock) {
                    success = true;
                }
            } catch (Exception e) {
                if (!(e instanceof TransactionAbortedException)) {
                    e.printStackTrace();
                }
                synchronized (elock) {
                    error = e;
                }

                try {
                    insertedTuples.put(tuple);
                    Database.getBufferPool().transactionComplete(tid, false);
                } catch (InterruptedException e2) {
                    e2.printStackTrace();
                }
            }
        }

        private void init(BTreeFile bf, BlockingQueue<List<Integer>> insertedTuples) {
            this.tid = new TransactionId();
            this.bf = bf;
            this.insertedTuples = insertedTuples;
            this.success = false;
            this.error = null;
            this.slock = new Object();
            this.elock = new Object();
        }

        public void rerun(BTreeFile bf, BlockingQueue<List<Integer>> insertedTuples) {
            init(bf, insertedTuples);
            run();
        }

        /**
         * @return 如果我们成功插入了元组则返回true
         */
        public boolean succeeded() {
            synchronized (slock) {
                return success;
            }
        }

        /**
         * @return 如果在插入元组时发生异常则返回该异常实例；否则返回null
         */
        public Exception getError() {
            synchronized (elock) {
                return error;
            }
        }
    }

}

