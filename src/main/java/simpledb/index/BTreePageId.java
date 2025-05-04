package simpledb.index;

import simpledb.storage.BufferPool;
import simpledb.storage.PageId;

import java.util.Objects;

/**
 * BTreeInternalPage、BTreeLeafPage、BTreeHeaderPage和BTreeRootPtrPage对象的唯一标识符。
 */
public class BTreePageId implements PageId {

    public final static int ROOT_PTR = 0;
    public final static int INTERNAL = 1;
    public final static int LEAF = 2;
    public final static int HEADER = 3;

    private final int tableId;
    private final int pgNo;
    private final int pgcateg;

    static public String categToString(int categ) {
        switch (categ) {
            case ROOT_PTR:
                return "ROOT_PTR";
            case INTERNAL:
                return "INTERNAL";
            case LEAF:
                return "LEAF";
            case HEADER:
                return "HEADER";
            default:
                throw new IllegalArgumentException("categ");
        }
    }

    /**
     * 构造函数。
     * 为特定表的特定页面创建页面ID结构。
     *
     * @param tableId 被引用的表
     * @param pgNo    该表中的页面编号
     * @param pgcateg 页面的类型
     */
    public BTreePageId(int tableId, int pgNo, int pgcateg) {
        this.tableId = tableId;
        this.pgNo = pgNo;
        this.pgcateg = pgcateg;
    }

    /**
     * @return 与此PageId关联的表
     */
    public int getTableId() {
        return tableId;
    }

    /**
     * @return 在getTableId()关联的表中的页面编号
     */
    public int getPageNumber() {
        return pgNo;
    }

    /**
     * @return 此页面的类别
     */
    public int pgcateg() {
        return pgcateg;
    }

    /**
     * @return 此页面的哈希码，由表号、页码和页面类别的组合表示（例如，如果PageId用作BufferPool中哈希表的键，则需要此哈希码）
     * @see BufferPool
     */
    public int hashCode() {
        return Objects.hash(tableId, pgNo, pgcateg);
    }

    /**
     * 将一个PageId与另一个进行比较。
     *
     * @param o 要比较的对象（必须是PageId类型）
     * @return 如果对象相等则返回true（即页面编号、表ID和页面类别都相同）
     */
    public boolean equals(Object o) {
        if (!(o instanceof BTreePageId))
            return false;
        BTreePageId p = (BTreePageId) o;
        return tableId == p.tableId && pgNo == p.pgNo && pgcateg == p.pgcateg;
    }

    public String toString() {
        return "(tableId: " + tableId +
                ", pgNo: " + pgNo +
                ", pgcateg: " + categToString(pgcateg) +
                ")";
    }

    /**
     * 将此对象表示为整数数组，用于写入磁盘。
     * 返回数组的大小必须包含与构造函数参数数量相对应的整数个数。
     */
    public int[] serialize() {
        int[] data = new int[3];

        data[0] = tableId;
        data[1] = pgNo;
        data[2] = pgcateg;

        return data;
    }

}
