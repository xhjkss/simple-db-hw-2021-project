package simpledb.storage;

import java.io.Serializable;

/**
 * RecordId 是对特定表的特定页面上的特定元组的引用。
 */
public class RecordId implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * 此 RecordId 引用的页面 ID。
     */
    private PageId pageId;

    /**
     * 此 RecordId 引用的页面内的元组编号。
     */
    private int tupleNo;

    /**
     * 创建一个引用指定 PageId 和元组编号的新 RecordId。
     *
     * @param pid 元组所在页面的 pageId
     * @param tupleno 页面内的元组编号
     */
    public RecordId(PageId pid, int tupleno) {
        this.pageId = pid;
        this.tupleNo = tupleno;
    }

    /**
     * @return 页面内的元组编号。
     */
    public int getTupleNumber() {
        return tupleNo;
    }

    /**
     * @return 此 RecordId 引用的页面 ID。
     */
    public PageId getPageId() {
        return pageId;
    }

    /**
     * 如果两个 RecordId 对象表示相同的元组，则认为它们相等。
     *
     * @param o
     * @return 如果 this 和 o 表示相同的元组，则为 True。
     */
    @Override
    public boolean equals(Object o) {
        if (o == this) {
            return true;
        } else if (o instanceof RecordId) {
            RecordId another = (RecordId) o;
            return pageId.equals(another.getPageId()) && tupleNo == another.getTupleNumber();
        }
        return false;
    }

    /**
     * 您应该实现 hashCode()，以便两个相等的 RecordId 实例(相对于 equals()方法)具有相同的 hashCode()
     *
     * @return 对于相等的 RecordId 对象相同的哈希值。
     */
    @Override
    public int hashCode() {
        // 简单位操作，高效但需避免冲突
        return (pageId.hashCode() << 5) + tupleNo;
    }

}
