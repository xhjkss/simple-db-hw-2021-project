package simpledb.storage;

import simpledb.common.Type;

import java.io.Serializable;
import java.util.*;

/**
 * TupleDesc 描述元组的架构
 */
public class TupleDesc implements Serializable {

    /**
     * 一个帮助类，用于帮助组织每个字段的信息
     */
    public static class TDItem implements Serializable {

        private static final long serialVersionUID = 1L;

        /**
         * 字段的类型
         */
        public final Type fieldType;

        /**
         * 字段的名称
         */
        public final String fieldName;

        public TDItem(Type t, String n) {
            this.fieldName = n;
            this.fieldType = t;
        }

        @Override
        public String toString() {
            return fieldName + "(" + fieldType + ")";
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) {
                return true;
            }
            if (o instanceof TDItem) {
                TDItem another = (TDItem) o;
                // 因为fieldName可能为null,所以都为null时视为name相同
                boolean nameEquals = (fieldName == null && another.fieldName == null)
                        || (fieldName == null && another.fieldName != null && another.fieldName.equals(".null"))
                        || (fieldName != null && another.fieldName == null && fieldName.equals(".null"))
                        || (fieldName != null && another.fieldName != null && fieldName.equals(another.fieldName));
                boolean typeEquals = fieldType.equals(another.fieldType);
                return nameEquals && typeEquals;
            }
            return false;
        }
    }

    /**
     * TODO:这里为了更好理解迭代器思想，直接编写自定义的迭代器
     */
    private class TDItemIterator implements Iterator<TDItem> {

        /**
         * 待迭代的字段信息数组
         */
        private TDItem[] tdItemAr;

        /**
         * 当前迭代的位置
         */
        private int pos = 0;

        /**
         * 构造函数
         *
         * @param tdItemAr 字段信息数组
         */
        private TDItemIterator(TDItem[] tdItemAr) {
            this.tdItemAr = tdItemAr;
        }


        @Override
        public boolean hasNext() {
            return tdItemAr.length > pos;
        }

        @Override
        public TDItem next() {
            if (!hasNext()) {
                throw new NoSuchElementException("没有下一个元素");
            }
            return tdItemAr[pos++];
        }
    }

    private static final long serialVersionUID = 1L;

    /**
     * 封装的字段类型和名称的数组
     */
    private TDItem[] tdItemAr;

    /**
     * 构造函数。创建一个新的元组架构描述 TupleDesc，其中包含指定的 TDItem 数组，仅内部使用
     *
     * @param tdItemAr
     */
    private TupleDesc(TDItem[] tdItemAr) {
        if (tdItemAr == null || tdItemAr.length == 0) {
            throw new IllegalArgumentException("tdItem数组必须非空且至少包含一个元素");
        }
        this.tdItemAr = tdItemAr;
    }

    /**
     * @return 一个迭代器，迭代此 TupleDesc 中包含的所有字段 TDItems
     */
    public Iterator<TDItem> iterator() {
        // TODO:这里为了更好理解迭代器思想，直接编写自定义的迭代器
        // return Arrays.stream(tdItemAr).iterator();
        return new TDItemIterator(tdItemAr);
    }

    /**
     * 创建一个具有 typeAr.length 字段的新 TupleDesc，其中包含指定类型的字段，以及关联的命名字段。
     *
     * @param typeAr  指定此 TupleDesc 中字段的数量和类型的数组。它必须至少包含一个条目
     * @param fieldAr 指定字段名称的数组。请注意，names 可能为 null
     */
    public TupleDesc(Type[] typeAr, String[] fieldAr) {
        if (typeAr.length == 0) {
            throw new IllegalArgumentException("类型数组至少包含一个元素");
        }
        if (typeAr.length != fieldAr.length) {
            throw new IllegalArgumentException("数组fieldAr长度必须和typeAr一致");
        }

        tdItemAr = new TDItem[typeAr.length];
        for (int i = 0; i < typeAr.length; i++) {
            tdItemAr[i] = new TDItem(typeAr[i], fieldAr[i]);
        }
    }

    /**
     * 构造函数。创建一个新的元组架构描述 TupleDesc，其中包含 typeAr.length 字段，其中包含指定类型的字段，以及匿名（未命名）字段。
     *
     * @param typeAr 指定此 TupleDesc 中字段的数量和类型的数组。它必须至少包含一个条目
     */
    public TupleDesc(Type[] typeAr) {
        if (typeAr.length == 0) {
            throw new IllegalArgumentException("类型数组至少包含一个元素");
        }
        tdItemAr = new TDItem[typeAr.length];
        for (int i = 0; i < typeAr.length; i++) {
            tdItemAr[i] = new TDItem(typeAr[i], null);
        }
    }

    /**
     * @return 此 TupleDesc 中的字段数
     */
    public int numFields() {
        return tdItemAr.length;
    }

    /**
     * 获取此 TupleDesc 的第 i 个字段的（可能为 null）字段名称。
     *
     * @param i 要返回的字段名称的索引。它必须是有效的索引。
     * @return 第 i 个字段的名称。
     * @throws NoSuchElementException 如果 i 不是有效的字段引用，则抛出异常
     */
    public String getFieldName(int i) throws NoSuchElementException {
        if (i < 0 || i >= tdItemAr.length) {
            throw new NoSuchElementException("索引越界");
        }
        return tdItemAr[i].fieldName;
    }

    /**
     * 获取此 TupleDesc 的第 i 个字段的类型。
     *
     * @param i 要获取其类型的字段的索引。它必须是有效的索引。
     * @return 第 i 个字段的类型
     * @throws NoSuchElementException 如果 i 不是有效的字段引用，则抛出异常
     */
    public Type getFieldType(int i) throws NoSuchElementException {
        if (i < 0 || i >= tdItemAr.length) {
            throw new NoSuchElementException("索引越界");
        }
        return tdItemAr[i].fieldType;
    }

    /**
     * 查找具有给定名称的字段的索引。
     *
     * @param name 字段的名称。
     * @return 第一个具有给定名称的字段的索引。
     * @throws NoSuchElementException 如果未找到具有匹配名称的字段，则抛出异常
     */
    public int fieldNameToIndex(String name) throws NoSuchElementException {
        if (name == null) {
            throw new NoSuchElementException();
        }
        for (int i = 0; i < tdItemAr.length; i++) {
            if (tdItemAr[i].fieldName != null && tdItemAr[i].fieldName.equals(name)) {
                return i;
            }
        }
        throw new NoSuchElementException("No field with name " + name);
    }

    /**
     * @return 此 TupleDesc 对应的元组的大小（以字节为单位）。请注意，来自给定 TupleDesc 的 Tuples 具有固定大小。
     */
    public int getSize() {
        int size = 0;
        for (TDItem tdItem : tdItemAr) {
            size += tdItem.fieldType.getLen();
        }
        return size;
    }


    /**
     * 将两个 TupleDesc 合并为一个，其中包含 td1.numFields + td2.numFields 字段。
     * <p>
     * 第一个 td1.numFields 来自 td1，其余来自 td2。
     *
     * @param td1 具有新 TupleDesc 的第一个字段的 TupleDesc
     * @param td2 具有 TupleDesc 最后字段的 TupleDesc
     * @return 新的 TupleDesc
     */
    public static TupleDesc merge(TupleDesc td1, TupleDesc td2) {
        int length1 = td1.numFields();
        int length2 = td2.numFields();
        int length = length1 + length2;
        TDItem[] newTdItemAr = new TDItem[length];
        System.arraycopy(td1.tdItemAr, 0, newTdItemAr, 0, length1);
        System.arraycopy(td2.tdItemAr, 0, newTdItemAr, length1, length2);
        return new TupleDesc(newTdItemAr);
    }

    /**
     * 将指定的对象与此 TupleDesc 进行比较，以确保相等。
     * <p>
     * 如果两个 TupleDesc 具有相同的项数，并且此 TupleDesc 中的第 i 种类型等于每个 i 的 o 中的第 i 种类型，则认为它们相等。
     *
     * @param o 与此 TupleDesc 比较是否相等的 Object。
     * @return 如果对象等于此 TupleDesc，则为 true，否则为 false。
     */
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (o instanceof TupleDesc) {
            TupleDesc other = (TupleDesc) o;
            if (this.numFields() != other.numFields()) {
                return false;
            }
            for (int i = 0; i < this.numFields(); i++) {
                if (!this.tdItemAr[i].equals(other.tdItemAr[i])) {
                    return false;
                }
            }
            return true;
        }
        return false;
    }

    public int hashCode() {
        // If you want to use TupleDesc as keys for HashMap, implement this so
        // that equal objects have equals hashCode() results
        throw new UnsupportedOperationException("unimplemented");
    }

    /**
     * 返回描述此描述符的 String。
     * <p>
     * 它应采用 “fieldType[0]（fieldName[0]）， ...， fieldType[M]（fieldName[M]）” 的形式，尽管确切的格式无关紧要。
     *
     * @return 返回此元组描述符的字符串表示
     */
    public String toString() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < tdItemAr.length; i++) {
            sb.append(tdItemAr[i].toString());
            if (i < tdItemAr.length - 1) {
                sb.append(", ");
            }
        }
        return sb.toString();
    }
}
