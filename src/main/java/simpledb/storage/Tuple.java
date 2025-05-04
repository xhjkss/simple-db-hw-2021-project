package simpledb.storage;

import java.io.Serializable;
import java.util.Arrays;
import java.util.Iterator;
import java.util.NoSuchElementException;


/**
 * Tuple 描述是页面中元组的类。
 * <p>
 * Tuple 元组具有由 TupleDesc 对象指定的指定架构，并包含 Field 对象以及每个字段的数据
 */
public class Tuple implements Serializable {

    /**
     * TODO:这里为了更好理解迭代器思想，直接编写自定义的迭代器
     */
    private class FieldIterator implements Iterator<Field> {

        /**
         * 迭代器的字段数组
         */
        private Field[] fieldAr;

        /**
         * 当前迭代的位置
         */
        private int pos = 0;

        /**
         * 构造函数
         *
         * @param fieldAr 字段数组
         */
        private FieldIterator(Field[] fieldAr) {
            this.fieldAr = fieldAr;
        }

        @Override
        public boolean hasNext() {
            return fieldAr.length > pos;
        }

        @Override
        public Field next() {
            if (!hasNext()) {
                throw new NoSuchElementException("没有下一个元素");
            }
            return fieldAr[pos++];
        }
    }

    private static final long serialVersionUID = 1L;

    /**
     * 这个元组的架构
     */
    private TupleDesc tupleDesc;

    /**
     * 这个元组的记录id
     */
    private RecordId recordId;

    /**
     * 这个元组的字段数组
     */
    private Field[] fieldAr;

    /**
     * 创建具有指定架构的新元组。
     *
     * @param td 这个元组的架构。它必须是至少具有一个字段的有效 TupleDesc 实例。
     */
    public Tuple(TupleDesc td) {
        this.tupleDesc = td;
        // TODO:初始化字段数组，这里不需要对数组中的元素进行初始化
        fieldAr = new Field[td.numFields()];
    }

    /**
     * @return 表示此 Tuple 对应架构的 TupleDesc。
     */
    public TupleDesc getTupleDesc() {
        return tupleDesc;
    }

    /**
     * @return 表示此元组在磁盘上的位置的记录id，RecordId，可能为 null
     */
    public RecordId getRecordId() {
        return recordId;
    }

    /**
     * 设置此元组的 RecordId 信息。
     *
     * @param rid 此元组的新 RecordId
     */
    public void setRecordId(RecordId rid) {
        this.recordId = rid;
    }

    /**
     * 更改此元组的第 i 个字段的值。
     *
     * @param i 要更改的字段的索引。它必须是有效的索引
     * @param f 字段的新值
     */
    public void setField(int i, Field f) {
        if (i < 0 || i >= fieldAr.length) {
            throw new IndexOutOfBoundsException("索引超出范围");
        }
        fieldAr[i] = f;
    }

    /**
     * 获取此元组的第 i 个字段的值。
     *
     * @param i 要返回的字段索引。必须是有效的索引
     * @return 第 i 个字段的值，如果尚未设置，则为 null。
     */
    public Field getField(int i) {
        if (i < 0 || i >= fieldAr.length) {
            throw new IndexOutOfBoundsException("索引超出范围");
        }
        return fieldAr[i];
    }

    /**
     * 将此 Tuple 的内容作为字符串返回。请注意，要通过系统测试，格式需要如下：
     * <p>
     * column1\tcolumn2\tcolumn3\t...\tcolumnN
     * <p>
     * 其中 \t 是任何空格（换行符除外）
     *
     * @return Tuple 的内容的字符串表示
     */
    public String toString() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < fieldAr.length; i++) {
            if (fieldAr[i] != null) {
                sb.append(fieldAr[i].toString());
            } else {
                sb.append("null");
            }
            if (i < fieldAr.length - 1) {
                sb.append("\t");
            }
        }
        sb.append("\n");
        return sb.toString();
    }

    /**
     * @return 迭代器，迭代此 Tuples 的所有字段
     */
    public Iterator<Field> fields() {
        // TODO:这里为了更好理解迭代器思想，直接编写自定义的迭代器
        // return Arrays.stream(fieldAr).iterator();
        return new FieldIterator(fieldAr);
    }

    /**
     * 重置此 TupleDesc 的 TupleDesc （仅影响 TupleDesc）
     *
     * @param td 新的 TupleDesc
     */
    public void resetTupleDesc(TupleDesc td) {
        this.tupleDesc = td;
    }
}
