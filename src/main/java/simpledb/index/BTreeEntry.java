package simpledb.index;

import simpledb.storage.Field;
import simpledb.storage.RecordId;

import java.io.Serializable;

/**
 * BTreeEntry的每个实例存储一个键值和两个子页面ID。
 * 它被BTreeInternalPage用作遍历内部存储条目的抽象。
 * 左子页面中的所有条目或元组应小于或等于键值，右子页面中的所有条目或元组应大于或等于键值。
 * <p>
 * 注意，更新BTreeEntry并不会实际改变由其recordId标识的页面上存储的数据。
 * 在更新BTreeEntry对象后，你必须调用BTreeInternalPage.updateEntry()才能使更改生效。
 *
 * @see BTreeInternalPage
 * @see BTreeInternalPage#updateEntry(BTreeEntry)
 */
public class BTreeEntry implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * 此条目的键值
     */
    private Field key;

    /**
     * 左子页面ID
     */
    private BTreePageId leftChild;

    /**
     * 右子页面ID
     */
    private BTreePageId rightChild;

    /**
     * 此条目的记录ID。
     * 如果未存储在任何页面上则为null。
     */
    private RecordId rid;

    /**
     * 创建新BTreeEntry的构造函数
     *
     * @param key        - 键值
     * @param leftChild  - 左子页面的页面ID
     * @param rightChild - 右子页面的页面ID
     */
    public BTreeEntry(Field key, BTreePageId leftChild, BTreePageId rightChild) {
        this.key = key;
        this.leftChild = leftChild;
        this.rightChild = rightChild;
    }

    /**
     * @return 返回键值
     */
    public Field getKey() {
        return key;
    }

    /**
     * @return 返回左子页面ID
     */
    public BTreePageId getLeftChild() {
        return leftChild;
    }

    /**
     * @return 返回右子页面ID
     */
    public BTreePageId getRightChild() {
        return rightChild;
    }

    /**
     * @return 返回此条目的记录ID，表示该条目在BTreeFile中的位置。如果该条目未存储在文件的任何页面上，可能为null
     */
    public RecordId getRecordId() {
        return rid;
    }

    /**
     * 设置此条目的键值。
	 * 注意，更新BTreeEntry并不会实际改变由其recordId标识的页面上存储的数据。
	 * 在调用此方法后，你必须调用BTreeInternalPage.updateEntry()才能使更改生效。
     *
     * @param key - 新的键值
     * @see BTreeInternalPage#updateEntry(BTreeEntry)
     */
    public void setKey(Field key) {
        this.key = key;
    }

    /**
     * 设置此条目的左子页面ID。
	 * 注意，更新BTreeEntry并不会实际改变由其recordId标识的页面上存储的数据。
	 * 在调用此方法后，你必须调用BTreeInternalPage.updateEntry()才能使更改生效。
     *
     * @param leftChild - 新的左子页面
     * @see BTreeInternalPage#updateEntry(BTreeEntry)
     */
    public void setLeftChild(BTreePageId leftChild) {
        this.leftChild = leftChild;
    }

    /**
     * 设置此条目的右子页面ID。
	 * 注意，更新BTreeEntry并不会实际改变由其recordId标识的页面上存储的数据。
	 * 在调用此方法后，你必须调用BTreeInternalPage.updateEntry()才能使更改生效。
     *
     * @param rightChild - 新的右子页面
     * @see BTreeInternalPage#updateEntry(BTreeEntry)
     */
    public void setRightChild(BTreePageId rightChild) {
        this.rightChild = rightChild;
    }

    /**
     * 设置此条目的记录ID
     *
     * @param rid - 新的记录ID
     */
    public void setRecordId(RecordId rid) {
        this.rid = rid;
    }

    /**
     * 打印此BTreeEntry的字符串表示
     */
    public String toString() {
        return "[" + leftChild.getPageNumber() + "|" + key + "|" + rightChild.getPageNumber() + "]";
    }

}

