package simpledb.index;

import simpledb.common.DbException;
import simpledb.common.Debug;
import simpledb.common.Type;
import simpledb.storage.BufferPool;
import simpledb.storage.Field;
import simpledb.storage.IntField;
import simpledb.storage.Page;
import simpledb.transaction.TransactionId;

import java.io.*;
import java.util.Arrays;

/**
 * BTreeHeaderPage的每个实例存储BTreeFile的一个页面的数据，并实现被BufferPool使用的Page接口。
 * <p>
 * TODO:主要作用如下：
 *  通过位图跟踪文件中页面的使用情况
 *  当需要新页面时，BTreeFile会查询头页面获取空闲页面
 *  如果一个头页面管理不了所有页面，会创建多个头页面并链接起来
 *
 * @see BTreeFile
 * @see BufferPool
 */
public class BTreeHeaderPage implements Page {
    private volatile boolean dirty = false;
    private volatile TransactionId dirtier = null;

    final static int INDEX_SIZE = Type.INT_TYPE.getLen();

    final BTreePageId pid;
    final byte[] header;
    final int numSlots;

    // 下一个头页面或0
    private int nextPage;
    // 上一个头页面或0
    private int prevPage;

    byte[] oldData;
    private final Byte oldDataLock = (byte) 0;

    /**
     * 从磁盘读取的一组字节数据创建BTreeHeaderPage。
     * BTreeHeaderPage的格式是两个指向下一个和上一个头页面的指针，后面跟着一组字节，用于指示文件中的哪些页面正在使用或可用
     *
     * @see BufferPool#getPageSize()
     */
    public BTreeHeaderPage(BTreePageId id, byte[] data) throws IOException {
        this.pid = id;
        this.numSlots = getNumSlots();
        DataInputStream dis = new DataInputStream(new ByteArrayInputStream(data));

        // 读取下一个页面和上一个页面指针
        try {
            Field f = Type.INT_TYPE.parse(dis);
            this.nextPage = ((IntField) f).getValue();
        } catch (java.text.ParseException e) {
            e.printStackTrace();
        }

        try {
            Field f = Type.INT_TYPE.parse(dis);
            this.prevPage = ((IntField) f).getValue();
        } catch (java.text.ParseException e) {
            e.printStackTrace();
        }

        // 分配并读取此页面的头部槽位
        header = new byte[getHeaderSize()];
        for (int i = 0; i < header.length; i++)
            header[i] = dis.readByte();

        dis.close();

        setBeforeImage();
    }

    /**
     * 初始时将头部中的所有槽位标记为已使用。
     */
    public void init() {
        Arrays.fill(header, (byte) 0xFF);
    }

    /**
     * 计算头部中的字节数，同时为指针预留空间
     */
    private static int getHeaderSize() {
        // pointerBytes: nextPage and prevPage pointers
        int pointerBytes = 2 * INDEX_SIZE;
        return BufferPool.getPageSize() - pointerBytes;
    }

    /**
     * 计算头部中的槽位数量
     */
    public static int getNumSlots() {
        return getHeaderSize() * 8;
    }

    /**
     * 返回这个页面在修改之前的视图 -- 用于恢复
     */
    public BTreeHeaderPage getBeforeImage() {
        try {
            byte[] oldDataRef = null;
            synchronized (oldDataLock) {
                oldDataRef = oldData;
            }
            return new BTreeHeaderPage(pid, oldDataRef);
        } catch (IOException e) {
            e.printStackTrace();
            //should never happen -- we parsed it OK before!
            System.exit(1);
        }
        return null;
    }

    public void setBeforeImage() {
        synchronized (oldDataLock) {
            oldData = getPageData().clone();
        }
    }

    /**
     * @return 与此页面关联的PageId
     */
    public BTreePageId getId() {
        return pid;
    }

    /**
     * 生成一个表示此页面内容的字节数组。
     * 用于将此页面序列化到磁盘。
     * <p>
     * 这里的不变量是：应该能够将getPageData生成的字节数组传递给BTreeHeaderPage构造函数，并生成一个完全相同的BTreeHeaderPage对象。
     *
     * @return 对应于此页面字节的字节数组。
     * @see #BTreeHeaderPage
     */
    public byte[] getPageData() {
        int len = BufferPool.getPageSize();
        ByteArrayOutputStream baos = new ByteArrayOutputStream(len);
        DataOutputStream dos = new DataOutputStream(baos);

        // write out the next and prev pointers
        try {
            dos.writeInt(nextPage);

        } catch (IOException e) {
            e.printStackTrace();
        }
        try {
            dos.writeInt(prevPage);

        } catch (IOException e) {
            e.printStackTrace();
        }

        // create the header of the page
        for (byte b : header) {
            try {
                dos.writeByte(b);
            } catch (IOException e) {
                // this really shouldn't happen
                e.printStackTrace();
            }
        }

        try {
            dos.flush();
        } catch (IOException e) {
            e.printStackTrace();
        }

        return baos.toByteArray();
    }

    /**
     * 生成一个对应于空BTreeHeaderPage的字节数组的静态方法。
     * 用于向文件添加新的空页面。将此方法的结果传递给BTreeHeaderPage构造函数将创建一个不包含任何有效数据的BTreeHeaderPage。
     *
     * @return 返回的字节数组。
     */
    public static byte[] createEmptyPageData() {
        int len = BufferPool.getPageSize();
        return new byte[len]; //all 0
    }

    /**
     * 获取上一个头页面的页面ID
     *
     * @return 上一个头页面的页面ID
     */
    public BTreePageId getPrevPageId() {
        if (prevPage == 0) {
            return null;
        }
        return new BTreePageId(pid.getTableId(), prevPage, BTreePageId.HEADER);
    }

    /**
     * 获取下一个头页面的页面ID
     *
     * @return 下一个头页面的页面ID
     */
    public BTreePageId getNextPageId() {
        if (nextPage == 0) {
            return null;
        }
        return new BTreePageId(pid.getTableId(), nextPage, BTreePageId.HEADER);
    }

    /**
     * 设置上一个头页面的页面ID
     *
     * @param id - 上一个头页面的页面ID
     * @throws DbException
     */
    public void setPrevPageId(BTreePageId id) throws DbException {
        if (id == null) {
            prevPage = 0;
        } else {
            if (id.getTableId() != pid.getTableId()) {
                throw new DbException("table id mismatch in setPrevPageId");
            }
            if (id.pgcateg() != BTreePageId.HEADER) {
                throw new DbException("prevPage must be a header page");
            }
            prevPage = id.getPageNumber();
        }
    }

    /**
     * 设置下一个头页面的页面ID
     *
     * @param id - 下一个头页面的页面ID
     * @throws DbException
     */
    public void setNextPageId(BTreePageId id) throws DbException {
        if (id == null) {
            nextPage = 0;
        } else {
            if (id.getTableId() != pid.getTableId()) {
                throw new DbException("table id mismatch in setNextPageId");
            }
            if (id.pgcateg() != BTreePageId.HEADER) {
                throw new DbException("nextPage must be a header page");
            }
            nextPage = id.getPageNumber();
        }
    }

    /**
     * 将此页面标记为脏/非脏状态，并记录进行修改的事务
     */
    public void markDirty(boolean dirty, TransactionId tid) {
        this.dirty = dirty;
        if (dirty) this.dirtier = tid;
    }

    /**
     * 返回最后一次将此页面标记为脏的事务的tid，如果页面不是脏的则返回null
     */
    public TransactionId isDirty() {
        if (this.dirty)
            return this.dirtier;
        else
            return null;
    }

    /**
     * 返回与槽位i关联的BTreeFile页面是否被使用
     */
    public boolean isSlotUsed(int i) {
        int headerbit = i % 8;
        int headerbyte = (i - headerbit) / 8;
        return (header[headerbyte] & (1 << headerbit)) != 0;
    }

    /**
     * 用于标记BTreeFile的页面是否被使用的抽象
     */
    public void markSlotUsed(int i, boolean value) {
        int headerbit = i % 8;
        int headerbyte = (i - headerbit) / 8;

        Debug.log(1, "BTreeHeaderPage.setSlot: setting slot %d to %b", i, value);
        if (value)
            header[headerbyte] |= 1 << headerbit;
        else
            header[headerbyte] &= (0xFF ^ (1 << headerbit));
    }

    /**
     * 获取第一个空槽位的索引
     *
     * @return 第一个空槽位的索引，如果不存在则返回-1
     */
    public int getEmptySlot() {
        for (int i = 0; i < header.length; i++) {
            if ((int) header[i] != 0xFF) {
                for (int j = 0; j < 8; j++) {
                    if (!isSlotUsed(i * 8 + j)) {
                        return i * 8 + j;
                    }
                }
            }
        }
        return -1;
    }
}
