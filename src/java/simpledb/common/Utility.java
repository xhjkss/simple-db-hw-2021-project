package simpledb.common;

import simpledb.storage.*;

import java.io.*;
import java.util.List;
import java.util.UUID;

/**
 * 一个帮助类，用于测试和实现随机功能
 */
public class Utility {

    /**
     * 返回一个长度为 len 的 {@link Type} 数组，其中填充了 {@link Type#INT_TYPE}
     *
     * @param len 生成的数组长度
     * @return 一个长度为 len 的 {@link Type} 数组，其中填充了 {@link Type#INT_TYPE}
     */
    public static Type[] getTypes(int len) {
        Type[] types = new Type[len];
        for (int i = 0; i < len; ++i)
            types[i] = Type.INT_TYPE;
        return types;
    }

    /**
     * 一个长度为 len 的 String 数组，其中填充了 val 中的（可能为 null）字符串，并在末尾附加了一个递增的整数（val1、val2 等）。
     *
     * @param len 生成的数组长度
     * @param val 填充时所用字符串，每个元素都将附加一个递增的整数
     * @return
     */
    public static String[] getStrings(int len, String val) {
        String[] strings = new String[len];
        for (int i = 0; i < len; ++i)
            strings[i] = val + i;
        return strings;
    }

    /**
     * 返回一个 TupleDesc，其中包含 n 个 {@link Type#INT_TYPE} 类型的字段，每个字段名为 name + n （name1、name2 等）。
     *
     * @param n
     * @param name
     * @return
     */
    public static TupleDesc getTupleDesc(int n, String name) {
        return new TupleDesc(getTypes(n), getStrings(n, name));
    }

    /**
     * 返回具有 n 个 {@link Type#INT_TYPE} 类型字段的 TupleDesc
     *
     * @param n 元组描述符的字段数
     * @return
     */
    public static TupleDesc getTupleDesc(int n) {
        return new TupleDesc(getTypes(n));
    }

    /**
     * 返回一个 Tuples，其中包含一个值为 n 且 RecordId(HeapPageId(1,2),3) 的 IntField
     *
     * @param n 填充时所用的整数
     * @return
     */
    public static Tuple getHeapTuple(int n) {
        Tuple tup = new Tuple(getTupleDesc(1));
        tup.setRecordId(new RecordId(new HeapPageId(1, 2), 3));
        tup.setField(0, new IntField(n));
        return tup;
    }

    /**
     * 返回一个 Tuples，每个 tupdata 元素都有一个 IntField 和 RecordId(HeapPageId(1,2))3)
     *
     * @param tupdata
     * @return
     */
    public static Tuple getHeapTuple(int[] tupdata) {
        Tuple tup = new Tuple(getTupleDesc(tupdata.length));
        tup.setRecordId(new RecordId(new HeapPageId(1, 2), 3));
        for (int i = 0; i < tupdata.length; ++i)
            tup.setField(i, new IntField(tupdata[i]));
        return tup;
    }

    /**
     * 返回一个具有 'width' 个字段类型为 IntField 的 Tuple，每个 IntField 的值为 n 和 RecordId(HeapPageId(1,2),3)
     *
     * @param n
     * @param width
     * @return
     */
    public static Tuple getHeapTuple(int n, int width) {
        Tuple tup = new Tuple(getTupleDesc(width));
        tup.setRecordId(new RecordId(new HeapPageId(1, 2), 3));
        for (int i = 0; i < width; ++i)
            tup.setField(i, new IntField(n));
        return tup;
    }

    /**
     * 返回一个具有 'width' 个字段类型为 IntField 的 Tuple，每个字段中的值为 tupledata[i]。不要设置它的 RecordId，因此不区分它属于哪种文件。
     *
     * @param tupledata
     * @param width
     * @return
     */
    public static Tuple getTuple(int[] tupledata, int width) {
        if (tupledata.length != width) {
            System.out.println("get Hash Tuple has the wrong length~");
            System.exit(1);
        }
        Tuple tup = new Tuple(getTupleDesc(width));
        for (int i = 0; i < width; ++i)
            tup.setField(i, new IntField(tupledata[i]));
        return tup;
    }

    /**
     * 一种实用程序方法，用于创建具有单个空页面的新 HeapFile，假设该路径尚不存在。
     * 如果路径存在，则文件将被覆盖。新表将添加到 Catalog 中，并将指定的列数作为 IntField。
     *
     * @param path
     * @param cols
     * @return
     * @throws IOException
     */
    public static HeapFile createEmptyHeapFile(String path, int cols)
            throws IOException {
        File f = new File(path);
        // touch the file
        FileOutputStream fos = new FileOutputStream(f);
        fos.write(new byte[0]);
        fos.close();

        HeapFile hf = openHeapFile(cols, f);
        HeapPageId pid = new HeapPageId(hf.getId(), 0);

        HeapPage page = null;
        try {
            page = new HeapPage(pid, HeapPage.createEmptyPageData());
        } catch (IOException e) {
            // this should never happen for an empty page; bail;
            throw new RuntimeException("failed to create empty page in HeapFile");
        }

        hf.writePage(page);
        return hf;
    }

    /**
     * 打开 HeapFile 并将其添加到目录中
     *
     * @param cols 表中的列数
     * @param f    存储表的文件的位置
     * @return 打开的表
     */
    public static HeapFile openHeapFile(int cols, File f) {
        // 创建 HeapFile 并将其添加到目录中
        TupleDesc td = getTupleDesc(cols);
        HeapFile hf = new HeapFile(f, td);
        Database.getCatalog().addTable(hf, UUID.randomUUID().toString());
        return hf;
    }

    public static HeapFile openHeapFile(int cols, String colPrefix, File f, TupleDesc td) {
        // 创建 HeapFile 并将其添加到目录中
        HeapFile hf = new HeapFile(f, td);
        Database.getCatalog().addTable(hf, UUID.randomUUID().toString());
        return hf;
    }

    public static HeapFile openHeapFile(int cols, String colPrefix, File f) {
        // 创建 HeapFile 并将其添加到目录中
        TupleDesc td = getTupleDesc(cols, colPrefix);
        return openHeapFile(cols, colPrefix, f, td);
    }

    public static String listToString(List<Integer> list) {
        StringBuilder out = new StringBuilder();
        for (Integer i : list) {
            if (out.length() > 0) out.append("\t");
            out.append(i);
        }
        return out.toString();
    }
}

