package simpledb.storage;

/**
 * PageId 是指向特定表的特定页面的接口
 */
public interface PageId {


    /**
     * 将此页面 ID 对象的表示形式返回为整数集合（用于日志记录）
     * 此类必须具有接受 n 个整数参数的构造函数，其中 n 是从 serialize 返回的数组中的整数个数。
     *
     * @return 一个整数数组，表示此页面 ID 对象的表示形式
     */
    int[] serialize();

    /**
     * @return 具有此 PageId 的唯一 TableId 哈希值
     */
    int getTableId();

    /**
     * @return 此页面的哈希值，由表号和页码的串联表示（例如，如果 PageId 用作 BufferPool 中哈希表中的键，则需要该页面的哈希值）
     * @see BufferPool
     */
    int hashCode();

    /**
     * 将一个 PageId 与另一个 PageId 进行比较。
     *
     * @param o 要比较的对象（必须是 PageId）
     * @return 如果对象相等（例如，页码和表 ID 相同），则为 true
     */
    boolean equals(Object o);

    /**
     * @return 返回此页面的页码
     */
    int getPageNumber();
}

