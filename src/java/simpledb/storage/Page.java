package simpledb.storage;

import simpledb.transaction.TransactionId;


/**
 * Page 是用于表示驻留在 BufferPool 中的页面的接口。
 * 通常，DbFiles 将从磁盘读取和写入页面。
 * 页面可能是“脏的”，这表示自上次写入磁盘以来已对其进行修改。
 * 出于恢复目的，页面必须具有以下格式的单个构造函数：Page（PageId id， byte[] data）
 */
public interface Page {

    /**
     * 返回此页面的id。
     * id 是页面的唯一标识符，可用于在磁盘上查找页面或确定该页面是否驻留在缓冲池中。
     *
     * @return 此页面的ID
     */
    PageId getId();

    /**
     * 获取上次弄脏此页面的事务的 id，如果页面干净，则为 null
     *
     * @return 上次弄脏此页面的事务 id，或 null
     */
    TransactionId isDirty();


    /**
     * 将此页的脏状态设置为由特定事务弄脏
     *
     * @param dirty 页面是否被修改，即是否脏
     * @param tid   事务id
     */
    void markDirty(boolean dirty, TransactionId tid);

    /**
     * 生成一个字节数组，表示此页面的内容。用于将此页面序列化到磁盘。
     * 这里的不变量是，应该可以将 getPageData 生成的字节数组传递给 Page 构造函数，并让它生成相同的 Page 对象。
     *
     * @return 此页面的字节数组。
     */
    byte[] getPageData();

    /**
     * 在对此页面进行任何修改之前，请提供此页面的表示形式。由 recovery 使用。
     *
     * @return 此页面的表示镜像
     */
    Page getBeforeImage();

    /**
     * 写入此页面的事务刚刚提交了它，将当前内容复制到 Before 镜像。
     */
    void setBeforeImage();
}
