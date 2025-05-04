package simpledb.index;

import simpledb.common.Catalog;
import simpledb.common.Database;
import simpledb.common.DbException;
import simpledb.common.Type;
import simpledb.storage.BufferPool;
import simpledb.storage.Page;
import simpledb.storage.TupleDesc;
import simpledb.transaction.TransactionId;

/**
 * BTreeInternalPage的每个实例存储BTreeFile的一个页面的数据，并实现了被BufferPool使用的Page接口。
 *
 * @see BTreeFile
 * @see BufferPool
 */
public abstract class BTreePage implements Page {
    protected volatile boolean dirty = false;
    protected volatile TransactionId dirtier = null;

    protected final static int INDEX_SIZE = Type.INT_TYPE.getLen();

    protected final BTreePageId pid;
    protected final TupleDesc td;
    protected final int keyField;

    // 父节点总是内部节点，或者对于根节点为0
    protected int parent;
    protected byte[] oldData;
    protected final Byte oldDataLock = (byte) 0;

    /**
     * 从磁盘读取的一组字节数据创建BTreeInternalPage。
     * BTreeInternalPage的格式包括：一组表示页面中使用的槽位的头部字节、一定数量的条目槽位，以及额外的字节用于存储父指针、一个额外的子指针
     * （具有m个条目的节点有m+1个指向子节点的指针），以及所有子页面的类别（叶子或内部）。
     * <p>
     * 具体来说，条目的数量等于：<p>
     * floor((BufferPool.getPageSize()*8 - 额外字节数*8) / (条目大小 * 8 + 1))
     * <p>
     * 其中条目大小是该索引节点中条目的大小（键 + 子指针），
     * 可以通过键字段和{@link Catalog#getTupleDesc}来确定。
     * 8位头部字的数量等于：
     * <p>
     * ceiling((条目槽位数 + 1) / 8)
     * <p>
     *
     * @param id  - 此页面的id
     * @param key - 索引所基于的字段
     * @see Database#getCatalog
     * @see Catalog#getTupleDesc
     * @see BufferPool#getPageSize()
     */
    public BTreePage(BTreePageId id, int key) {
        this.pid = id;
        this.keyField = key;
        this.td = Database.getCatalog().getTupleDesc(id.getTableId());
    }

    /**
     * @return 与此页面关联的PageId。
     */
    public BTreePageId getId() {
        return pid;
    }

    /**
     * 静态方法，用于生成对应于空BTreePage的字节数组。
     * 用于向文件添加新的空页面。将此方法的结果传递给BTreeInternalPage或
     * BTreeLeafPage构造函数将创建一个没有有效条目的BTreePage。
     *
     * @return 返回的字节数组。
     */
    public static byte[] createEmptyPageData() {
        int len = BufferPool.getPageSize();
        return new byte[len]; //all 0
    }

    /**
     * 获取此页面的父页面id
     *
     * @return 父页面id
     */
    public BTreePageId getParentId() {
        if (parent == 0) {
            return BTreeRootPtrPage.getId(pid.getTableId());
        }
        return new BTreePageId(pid.getTableId(), parent, BTreePageId.INTERNAL);
    }

    /**
     * 设置父页面id
     *
     * @param id - 此页面的父页面id
     * @throws DbException 如果id无效则抛出异常
     */
    public void setParentId(BTreePageId id) throws DbException {
        if (id == null) {
            throw new DbException("parent id must not be null");
        }
        if (id.getTableId() != pid.getTableId()) {
            throw new DbException("table id mismatch in setParentId");
        }
        if (id.pgcateg() != BTreePageId.INTERNAL && id.pgcateg() != BTreePageId.ROOT_PTR) {
            throw new DbException("parent must be an internal node or root pointer");
        }
        if (id.pgcateg() == BTreePageId.ROOT_PTR) {
            parent = 0;
        } else {
            parent = id.getPageNumber();
        }
    }

    /**
     * 将此页面标记为脏/非脏页面，并记录进行修改的事务
     */
    public void markDirty(boolean dirty, TransactionId tid) {
        this.dirty = dirty;
        if (dirty) this.dirtier = tid;
    }

    /**
     * 返回最后一次将此页面弄脏的事务id，如果页面不是脏的则返回null
     */
    public TransactionId isDirty() {
        if (this.dirty)
            return this.dirtier;
        else
            return null;
    }

    /**
     * 返回此页面上的空槽位数量
     */
    public abstract int getNumEmptySlots();

    /**
     * 返回与此页面上的槽位是否已被使用
     */
    public abstract boolean isSlotUsed(int i);

}

