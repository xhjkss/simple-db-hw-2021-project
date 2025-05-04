package simpledb.storage;

import java.util.Objects;

/**
 * HeapPage 对象的唯一标识符
 */
public class HeapPageId implements PageId {

    /**
     * HeapPageId 对应的表 ID
     */
    private int tableId;

    /**
     * HeapPageId 对应的页码
     */
    private int pageNo;

    /**
     * 构造函数，为特定表的特定页面创建HeapPageId结构
     *
     * @param tableId 正在引用的表的id
     * @param pgNo    该表中的页码
     */
    public HeapPageId(int tableId, int pgNo) {
        this.tableId = tableId;
        this.pageNo = pgNo;
    }

    /**
     * @return 与此 PageId 关联的表id
     */
    public int getTableId() {
        return tableId;
    }

    /**
     * @return 与此 PageId 关联的表中的页码
     */
    public int getPageNumber() {
        return pageNo;
    }

    /**
     * @return 此页面的哈希值，由表号和页码的组合表示（例如，如果 PageId 用作 BufferPool 中哈希表中的键，则需要）。
     * @see BufferPool
     */
    public int hashCode() {
        return Objects.hash(tableId, pageNo);
    }

    /**
     * 将一个 PageId 与另一个 PageId 进行比较
     *
     * @param o 要比较的对象（必须是 PageId）
     * @return 如果对象相等（例如，页码和表 ID 相同），则为 true
     */
    public boolean equals(Object o) {
        if (o == this) {
            return true;
        }
        if (o instanceof PageId) {
            PageId another = (PageId) o;
            return this.pageNo == another.getPageNumber() && this.tableId == another.getTableId();
        }
        return false;
    }

    /**
     * 将此对象的表示形式返回为整数数组，以便写入磁盘。返回数组的大小必须包含整数个数，该整数个数对应于其中一个构造函数的 args 数。
     */
    public int[] serialize() {
        int[] data = new int[2];

        data[0] = getTableId();
        data[1] = getPageNumber();

        return data;
    }

}
