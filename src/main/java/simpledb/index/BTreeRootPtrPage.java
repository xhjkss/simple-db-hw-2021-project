package simpledb.index;

import simpledb.common.DbException;
import simpledb.storage.BufferPool;
import simpledb.storage.Page;
import simpledb.transaction.TransactionId;

import java.io.*;

/**
 * BTreeRootPtrPage 存储了 B+ 树中使用的根节点指针，并实现了被 BufferPool 使用的 Page 接口
 *
 * @see BufferPool
 */
public class BTreeRootPtrPage implements Page {
    // size of this page
    public final static int PAGE_SIZE = 9;

    private boolean dirty = false;
    private TransactionId dirtier = null;

    private final BTreePageId pid;

    private int root;
    private int rootCategory;
    private int header;

    private byte[] oldData;

    /**
     * 构造函数。
	 * 从磁盘读取的一组字节数据构造 BTreeRootPtrPage。
	 * BTreeRootPtrPage 的格式包括：根节点的页面编号（整数），接着是一个字节用于编码根页面的类别（叶子或内部节点），最后是第一个头页面的页面编号（整数）
     */
    public BTreeRootPtrPage(BTreePageId id, byte[] data) throws IOException {
        this.pid = id;
        DataInputStream dis = new DataInputStream(new ByteArrayInputStream(data));

        // 读取根指针
        root = dis.readInt();
        rootCategory = dis.readByte();

        // 读取头指针
        header = dis.readInt();

        setBeforeImage();
    }

    public void setBeforeImage() {
        oldData = getPageData().clone();
    }

    /**
     * @return 与此页面关联的PageId。
     */
    public BTreePageId getId() {
        return pid;
    }

    /**
     * 每个表只有一个 BTreeRootPtrPage 实例。
     * 这个静态方法与 getId() 分开，是为了保持 Page 接口的一致性
     *
     * @param tableid - 此表的表ID
     * @return 给定表的根指针页面ID
     */
    public static BTreePageId getId(int tableid) {
        return new BTreePageId(tableid, 0, BTreePageId.ROOT_PTR);
    }

    /**
     * 生成一个字节数组，表示这个根指针页面的内容，用于将这个根指针页面序列化到磁盘。
	 * 这里的不变量是：将通过 getPageData 生成的字节数组传递给 BTreeRootPtrPage 构造函数时，应该能够生成一个完全相同的 BTreeRootPtrPage 对象。
     *
     * @return 对应于这个根指针页面字节的字节数组。
     */
    public byte[] getPageData() {
        ByteArrayOutputStream baos = new ByteArrayOutputStream(PAGE_SIZE);
        DataOutputStream dos = new DataOutputStream(baos);

        // write out the root pointer (page number of the root page)
        try {
            dos.writeInt(root);
        } catch (IOException e) {
            e.printStackTrace();
        }

        // write out the category of the root page (leaf or internal)
        try {
            dos.writeByte((byte) rootCategory);
        } catch (IOException e) {
            e.printStackTrace();
        }

        // write out the header pointer (page number of the first header page)
        try {
            dos.writeInt(header);
        } catch (IOException e) {
            e.printStackTrace();
        }

        try {
            dos.flush();
        } catch (IOException e) {
            e.printStackTrace();
        }

        return baos.toByteArray();
    }

    /**
     * 静态方法，用于生成对应于空 BTreeRootPtrPage 的字节数组，用于向文件添加新的空页面。
     * 将此方法的结果传递给 BTreeRootPtrPage 构造函数将创建一个没有有效条目的 BTreeRootPtrPage。
     *
     * @return 返回的字节数组。
     */
    public static byte[] createEmptyPageData() {
        return new byte[PAGE_SIZE]; //all 0
    }

    public void markDirty(boolean dirty, TransactionId tid) {
        this.dirty = dirty;
        if (dirty) this.dirtier = tid;
    }

    public TransactionId isDirty() {
        if (this.dirty)
            return this.dirtier;
        else
            return null;
    }

    /**
     * 返回此页面在修改之前的视图 -- 用于恢复
     */
    public BTreeRootPtrPage getBeforeImage() {
        try {
            return new BTreeRootPtrPage(pid, oldData);
        } catch (IOException e) {
            e.printStackTrace();
            //should never happen -- we parsed it OK before!
            System.exit(1);
        }
        return null;
    }

    /**
     * 获取此 B+ 树中根页面的 id
     *
     * @return 根页面的 id
     */
    public BTreePageId getRootId() {
        if (root == 0) {
            return null;
        }
        return new BTreePageId(pid.getTableId(), root, rootCategory);
    }

    /**
     * 设置此 B+ 树中根页面的 id
     *
     * @param id - 根页面的 id
     * @throws DbException 如果 id 无效，则抛出异常
     */
    public void setRootId(BTreePageId id) throws DbException {
        if (id == null) {
            root = 0;
        } else {
            if (id.getTableId() != pid.getTableId()) {
                throw new DbException("table id mismatch in setRootId");
            }
            if (id.pgcateg() != BTreePageId.INTERNAL && id.pgcateg() != BTreePageId.LEAF) {
                throw new DbException("root must be an internal node or leaf node");
            }
            root = id.getPageNumber();
            rootCategory = id.pgcateg();
        }
    }

    /**
     * 获取第一个头页面的id，如果不存在则返回null
     *
     * @return 第一个头页面的id
     */
    public BTreePageId getHeaderId() {
        if (header == 0) {
            return null;
        }
        return new BTreePageId(pid.getTableId(), header, BTreePageId.HEADER);
    }

    /**
     * 设置第一个头页面的页面id
     *
     * @param id - 第一个头页面的id
     * @throws DbException 如果id无效
     */
    public void setHeaderId(BTreePageId id) throws DbException {
        if (id == null) {
            header = 0;
        } else {
            if (id.getTableId() != pid.getTableId()) {
                throw new DbException("table id mismatch in setHeaderId");
            }
            if (id.pgcateg() != BTreePageId.HEADER) {
                throw new DbException("header must be of type BTreePageId.HEADER");
            }
            header = id.getPageNumber();
        }
    }

    /**
     * 获取根指针页面的页面大小
     *
     * @return 页面大小
     */
    public static int getPageSize() {
        return PAGE_SIZE;
    }

}

