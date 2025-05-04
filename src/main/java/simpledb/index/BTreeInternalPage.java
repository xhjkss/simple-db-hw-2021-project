package simpledb.index;

import java.util.*;
import java.io.*;

import simpledb.common.Catalog;
import simpledb.common.Database;
import simpledb.common.Type;
import simpledb.execution.Predicate.Op;
import simpledb.common.DbException;
import simpledb.common.Debug;
import simpledb.storage.BufferPool;
import simpledb.storage.Field;
import simpledb.storage.IntField;
import simpledb.storage.RecordId;

/**
 * BTreeInternalPage的每个实例存储BTreeFile的一个页面的数据，并实现了被BufferPool使用的Page接口。
 *
 * @see BTreeFile
 * @see BufferPool
 */
public class BTreeInternalPage extends BTreePage {
    private final byte[] header;
    private final Field[] keys;
    private final int[] children;
    private final int numSlots;

    // 子页面类别：叶子节点或内部节点
    private int childCategory;

    public void checkRep(Field lowerBound, Field upperBound, boolean checkOccupancy, int depth) {
        Field prev = lowerBound;
        assert (this.getId().pgcateg() == BTreePageId.INTERNAL);

        Iterator<BTreeEntry> it = this.iterator();
        while (it.hasNext()) {
            Field f = it.next().getKey();
            assert (null == prev || prev.compare(Op.LESS_THAN_OR_EQ, f));
            prev = f;
        }

        assert null == upperBound || null == prev || (prev.compare(Op.LESS_THAN_OR_EQ, upperBound));

        assert !checkOccupancy || depth <= 0 || (getNumEntries() >= getMaxEntries() / 2);
    }

    /**
     * 从磁盘读取的一组字节数据创建BTreeInternalPage。
     * BTreeInternalPage的格式包括：一组表示页面中使用的槽位的头部字节、一定数量的条目槽位，以及额外的字节用于存储父指针、一个额外的子指针（具有m个条目的节点有m+1个指向子节点的指针），以及所有子页面的类别（叶子或内部）。
     * 具体来说，条目的数量等于：
     * <p>
     * floor((BufferPool.getPageSize()*8 - 额外字节数*8) / (条目大小 * 8 + 1))
     * <p>
     * 其中条目大小是该索引节点中条目的大小（键 + 子指针），可以通过键字段和{@link Catalog#getTupleDesc}来确定。
     * 8位头部字的数量等于：
     * <p>
     * ceiling((条目槽位数 + 1) / 8)
     * <p>
     * <p>
     * TODO:疑问：为啥这里的头部字数量是ceiling((条目槽位数 + 1) / 8)，而不是ceiling(条目槽位数 / 8)？
     *      AI回答：
     *          这里的头部字节数量是ceiling((条目槽位数 + 1) / 8)而不是ceiling(条目槽位数 / 8)，是因为B+树内部节点有一个特殊的结构特点：
     *          对于有m个键的内部节点，它需要m+1个指向子节点的指针。这是B+树的基本性质 - 一个内部节点如果有m个键，就必须有m+1个子节点指针。
     *          在头部位图中，每个位对应一个槽位的使用状态。由于内部节点需要跟踪m个键和m+1个子指针的使用情况，所以总共需要m+1个位（而不仅仅是m个）。
     *          这与 HeapPage和 BTreeLeafPage的实现不同，因为在那些页面类型中，每个槽位只对应一个元组或记录，而在 BTreeInternalPage中，我们需要额外跟踪那个"多出来"的子指针。
     *          这就是为什么头部字节数计算公式中要加1的原因。
     *
     * @param id   - 此页面的id
     * @param data - 此页面的原始数据
     * @param key  - 索引所基于的字段
     * @see Database#getCatalog
     * @see Catalog#getTupleDesc
     * @see BufferPool#getPageSize()
     */
    public BTreeInternalPage(BTreePageId id, byte[] data, int key) throws IOException {
        super(id, key);
        // TODO:这里加一就是算上额外的一个子结点指针槽位bit(在第一个条目Entry的左侧)
        this.numSlots = getMaxEntries() + 1;
        DataInputStream dis = new DataInputStream(new ByteArrayInputStream(data));

        // 读取父指针
        try {
            Field f = Type.INT_TYPE.parse(dis);
            this.parent = ((IntField) f).getValue();
        } catch (java.text.ParseException e) {
            e.printStackTrace();
        }

        // 读取子页面类别
        childCategory = dis.readByte();

        // 分配并读取此页面的头部槽位
        header = new byte[getHeaderSize()];
        for (int i = 0; i < header.length; i++)
            header[i] = dis.readByte();

        keys = new Field[numSlots];
        try {
            /**
             * 分配并读取此页面的键
             * TODO:
             *  因为有m个键的节点有m+1个指针，这里的numSlots=m+1
             *  键槽位索引从1开始，因为第一个键槽位不使用，即keys[0] = null不使用
             */
            keys[0] = null;
            for (int i = 1; i < keys.length; i++)
                keys[i] = readNextKey(dis, i);
        } catch (NoSuchElementException e) {
            e.printStackTrace();
        }

        children = new int[numSlots];
        try {
            // 分配并读取此页面的子指针
            for (int i = 0; i < children.length; i++)
                children[i] = readNextChild(dis, i);
        } catch (NoSuchElementException e) {
            e.printStackTrace();
        }
        dis.close();

        setBeforeImage();
    }

    /**
     * 获取此页面可以容纳的最大条目数（键的数量）
     * <p>
     * TODO:其中条目大小是该索引节点中条目的大小（键 + 子指针），可以通过键字段和{@link Catalog#getTupleDesc}来确定。
     */
    public int getMaxEntries() {
        int keySize = td.getFieldType(keyField).getLen();
        // TODO:bitsPerEntryIncludingHeader:一个关键字，一个子结点指针，一个槽位bit(这个槽位可以同时判断对应条码Entry的键槽位，其右侧子结点指针槽位)
        int bitsPerEntryIncludingHeader = keySize * 8 + INDEX_SIZE * 8 + 1;
        // TODO:extraBits:一个父指针，子页面类别，额外的一个子结点指针，额外的一个子结点指针对应的一个槽位bit
        int extraBits = 2 * INDEX_SIZE * 8 + 8 + 1;
        return (BufferPool.getPageSize() * 8 - extraBits) / bitsPerEntryIncludingHeader;
    }

    /**
     * 计算B+树内部节点页面中头部的字节数，其中每个条目占用entrySize字节
     * <p>
     * TODO:其中条目大小是该索引节点中条目的大小（键 + 子指针），可以通过键字段和{@link Catalog#getTupleDesc}来确定。
     *
     * @return 头部的字节数
     */
    private int getHeaderSize() {
        // TODO:这里加一就是算上额外的一个子结点指针槽位bit
        int slotsPerPage = getMaxEntries() + 1;
        int hb = (slotsPerPage / 8);
        if (hb * 8 < slotsPerPage) hb++;
        return hb;
    }

    /**
     * 返回此页面在修改之前的视图 -- 用于恢复操作
     */
    public BTreeInternalPage getBeforeImage() {
        try {
            byte[] oldDataRef = null;
            synchronized (oldDataLock) {
                oldDataRef = oldData;
            }
            return new BTreeInternalPage(pid, oldDataRef, keyField);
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
     * 从源文件读取键
     */
    private Field readNextKey(DataInputStream dis, int slotId) throws NoSuchElementException {
        // 如果关联的位未设置，向前读取到下一个键，跳过当前的空值键，并返回null。
        if (!isSlotUsed(slotId)) {
            for (int i = 0; i < td.getFieldType(keyField).getLen(); i++) {
                try {
                    dis.readByte();
                } catch (IOException e) {
                    throw new NoSuchElementException("error reading empty key");
                }
            }
            return null;
        }

        // 读取键字段
        Field f = null;
        try {
            f = td.getFieldType(keyField).parse(dis);
        } catch (java.text.ParseException e) {
            e.printStackTrace();
            throw new NoSuchElementException("parsing error!");
        }

        return f;
    }

    /**
     * 从源文件读取子节点指针
     */
    private int readNextChild(DataInputStream dis, int slotId) throws NoSuchElementException {
        // 如果关联的位未设置，向前读取到下一个子指针，跳过当前的空值子指针，并返回-1。
        if (!isSlotUsed(slotId)) {
            for (int i = 0; i < INDEX_SIZE; i++) {
                try {
                    dis.readByte();
                } catch (IOException e) {
                    throw new NoSuchElementException("error reading empty child pointer");
                }
            }
            return -1;
        }

        // 读取子指针
        int child = -1;
        try {
            Field f = Type.INT_TYPE.parse(dis);
            child = ((IntField) f).getValue();
        } catch (java.text.ParseException e) {
            e.printStackTrace();
            throw new NoSuchElementException("parsing error!");
        }

        return child;
    }

    /**
     * 生成一个表示此页面内容的字节数组。
     * 用于将此页面序列化到磁盘。
     * <p>
     * 这里的不变量是：将getPageData生成的字节数组
     * 传递给BTreeInternalPage构造函数时，应该能够
     * 生成一个完全相同的BTreeInternalPage对象。
     *
     * @return 对应于此页面字节的字节数组
     * @see #BTreeInternalPage
     */
    public byte[] getPageData() {
        int len = BufferPool.getPageSize();
        ByteArrayOutputStream baos = new ByteArrayOutputStream(len);
        DataOutputStream dos = new DataOutputStream(baos);

        // 写出父指针
        try {
            dos.writeInt(parent);

        } catch (IOException e) {
            e.printStackTrace();
        }

        // 写出子页面类别
        try {
            dos.writeByte((byte) childCategory);
        } catch (IOException e) {
            e.printStackTrace();
        }

        // 创建页面的头部
        for (byte b : header) {
            try {
                dos.writeByte(b);
            } catch (IOException e) {
                // this really shouldn't happen
                e.printStackTrace();
            }
        }

        // 创建键，TODO:槽位索引从0开始，但是0槽位代表第一个条目Entry的左侧子结点槽位，所以这里从1开始遍历处理对应条目Entry
        for (int i = 1; i < keys.length; i++) {
            // 空槽位
            if (!isSlotUsed(i)) {
                for (int j = 0; j < td.getFieldType(keyField).getLen(); j++) {
                    try {
                        dos.writeByte(0);
                    } catch (IOException e) {
                        e.printStackTrace();
                    }

                }
                continue;
            }

            // 非空槽位
            try {
                keys[i].serialize(dos);
            } catch (IOException e) {
                e.printStackTrace();
            }

        }

        // 创建子指针
        for (int i = 0; i < children.length; i++) {
            // 空槽位
            if (!isSlotUsed(i)) {
                for (int j = 0; j < INDEX_SIZE; j++) {
                    try {
                        dos.writeByte(0);
                    } catch (IOException e) {
                        e.printStackTrace();
                    }

                }
                continue;
            }

            // 非空槽位
            try {
                dos.writeInt(children[i]);

            } catch (IOException e) {
                e.printStackTrace();
            }
        }

        // 填充
        int zerolen = BufferPool.getPageSize() - (INDEX_SIZE + 1 + header.length +
                td.getFieldType(keyField).getLen() * (keys.length - 1) + INDEX_SIZE * children.length);
        byte[] zeroes = new byte[zerolen];
        try {
            dos.write(zeroes, 0, zerolen);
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
     * 从页面中删除指定的条目（键 + 1个子指针）。recordId用于查找指定的条目，因此不能为空。
     * 删除后，条目的recordId应设置为null，以表明它不再存储在任何页面上。
     *
     * @param e                要删除的条目
     * @param deleteRightChild - 如果为true，删除右子节点；否则删除左子节点
     * @throws DbException 如果此条目不在此页面上，或条目槽位已经为空，则抛出异常
     */
    private void deleteEntry(BTreeEntry e, boolean deleteRightChild) throws DbException {
        RecordId rid = e.getRecordId();
        if (rid == null)
            throw new DbException("tried to delete entry with null rid");
        if ((rid.getPageId().getPageNumber() != pid.getPageNumber()) || (rid.getPageId().getTableId() != pid.getTableId()))
            throw new DbException("tried to delete entry on invalid page or table");
        if (!isSlotUsed(rid.getTupleNumber()))
            throw new DbException("tried to delete null entry.");
        if (deleteRightChild) {
            markSlotUsed(rid.getTupleNumber(), false);
        } else {
            for (int i = rid.getTupleNumber() - 1; i >= 0; i--) {
                if (isSlotUsed(i)) {
                    children[i] = children[rid.getTupleNumber()];
                    markSlotUsed(rid.getTupleNumber(), false);
                    break;
                }
            }
        }
        e.setRecordId(null);
    }

    /**
     * 从页面中删除指定的条目（键 + 右子指针）。
     * recordId用于查找指定的条目，因此不能为空。
     * 删除后，条目的recordId应设置为null，以表明它不再存储在任何页面上。
     *
     * @param e 要删除的条目
     * @throws DbException 如果此条目不在此页面上，或条目槽位已经为空，则抛出异常
     */
    public void deleteKeyAndRightChild(BTreeEntry e) throws DbException {
        deleteEntry(e, true);
    }

    /**
     * 从页面中删除指定的条目（键 + 左子指针）。
     * recordId用于查找指定的条目，因此不能为空。删除后，条目的recordId应设置为null，以表明它不再存储在任何页面上。
     *
     * @param e 要删除的条目
     * @throws DbException 如果此条目不在此页面上，或条目槽位已经为空，则抛出异常
     */
    public void deleteKeyAndLeftChild(BTreeEntry e) throws DbException {
        deleteEntry(e, false);
    }

    /**
     * 更新指定recordId位置的条目的键和/或子指针。
     *
     * @param e - 包含更新后的键和/或子指针的条目
     * @throws DbException 如果此条目不在此页面上，条目槽位已经为空，或更新此键会导致页面上的条目顺序混乱，则抛出异常
     */
    public void updateEntry(BTreeEntry e) throws DbException {
        RecordId rid = e.getRecordId();
        if (rid == null)
            throw new DbException("tried to update entry with null rid");
        if ((rid.getPageId().getPageNumber() != pid.getPageNumber()) || (rid.getPageId().getTableId() != pid.getTableId()))
            throw new DbException("tried to update entry on invalid page or table");
        if (!isSlotUsed(rid.getTupleNumber()))
            throw new DbException("tried to update null entry.");

        for (int i = rid.getTupleNumber() + 1; i < numSlots; i++) {
            if (isSlotUsed(i)) {
                if (keys[i].compare(Op.LESS_THAN, e.getKey())) {
                    throw new DbException("attempt to update entry with invalid key " + e.getKey() +
                            " HINT: updated key must be less than or equal to keys on the right");
                }
                break;
            }
        }
        for (int i = rid.getTupleNumber() - 1; i >= 0; i--) {
            if (isSlotUsed(i)) {
                if (i > 0 && keys[i].compare(Op.GREATER_THAN, e.getKey())) {
                    throw new DbException("attempt to update entry with invalid key " + e.getKey() +
                            " HINT: updated key must be greater than or equal to keys on the left");
                }
                children[i] = e.getLeftChild().getPageNumber();
                break;
            }
        }
        children[rid.getTupleNumber()] = e.getRightChild().getPageNumber();
        keys[rid.getTupleNumber()] = e.getKey();
    }

    /**
     * 将指定的条目添加到页面中；条目的recordId应该被更新以反映它现在存储在此页面上。
     *
     * @param e 要添加的条目
     * @throws DbException 如果页面已满（没有空槽位）或键字段类型、表ID或子页面类别不匹配，或条目无效，则抛出异常
     */
    public void insertEntry(BTreeEntry e) throws DbException {
        if (!e.getKey().getType().equals(td.getFieldType(keyField)))
            throw new DbException("key field type mismatch, in insertEntry");

        if (e.getLeftChild().getTableId() != pid.getTableId() || e.getRightChild().getTableId() != pid.getTableId())
            throw new DbException("table id mismatch in insertEntry");

        if (childCategory == 0) {
            if (e.getLeftChild().pgcateg() != e.getRightChild().pgcateg())
                throw new DbException("child page category mismatch in insertEntry");

            childCategory = e.getLeftChild().pgcateg();
        } else if (e.getLeftChild().pgcateg() != childCategory || e.getRightChild().pgcateg() != childCategory)
            throw new DbException("child page category mismatch in insertEntry");

        // 如果这是第一个条目，添加它并返回
        if (getNumEmptySlots() == getMaxEntries()) {
            children[0] = e.getLeftChild().getPageNumber();
            children[1] = e.getRightChild().getPageNumber();
            keys[1] = e.getKey();
            markSlotUsed(0, true);
            markSlotUsed(1, true);
            e.setRecordId(new RecordId(pid, 1));
            return;
        }

        // 查找第一个空槽位，从1开始
        int emptySlot = -1;
        for (int i = 1; i < numSlots; i++) {
            if (!isSlotUsed(i)) {
                emptySlot = i;
                break;
            }
        }

        if (emptySlot == -1)
            throw new DbException("called insertEntry on page with no empty slots.");

        // 查找与此条目中的左子节点或右子节点匹配的子指针
        int lessOrEqKey = -1;
        for (int i = 0; i < numSlots; i++) {
            if (isSlotUsed(i)) {
                if (children[i] == e.getLeftChild().getPageNumber() || children[i] == e.getRightChild().getPageNumber()) {
                    if (i > 0 && keys[i].compare(Op.GREATER_THAN, e.getKey())) {
                        throw new DbException("attempt to insert invalid entry with left child " +
                                e.getLeftChild().getPageNumber() + ", right child " +
                                e.getRightChild().getPageNumber() + " and key " + e.getKey() +
                                " HINT: one of these children must match an existing child on the page" +
                                " and this key must be correctly ordered in between that child's" +
                                " left and right keys");
                    }
                    lessOrEqKey = i;
                    if (children[i] == e.getRightChild().getPageNumber()) {
                        children[i] = e.getLeftChild().getPageNumber();
                    }
                } else if (lessOrEqKey != -1) {
                    // 验证下一个键大于或等于我们正在插入的键
                    if (keys[i].compare(Op.LESS_THAN, e.getKey())) {
                        throw new DbException("attempt to insert invalid entry with left child " +
                                e.getLeftChild().getPageNumber() + ", right child " +
                                e.getRightChild().getPageNumber() + " and key " + e.getKey() +
                                " HINT: one of these children must match an existing child on the page" +
                                " and this key must be correctly ordered in between that child's" +
                                " left and right keys");
                    }
                    break;
                }
            }
        }

        if (lessOrEqKey == -1) {
            throw new DbException("attempt to insert invalid entry with left child " +
                    e.getLeftChild().getPageNumber() + ", right child " +
                    e.getRightChild().getPageNumber() + " and key " + e.getKey() +
                    " HINT: one of these children must match an existing child on the page" +
                    " and this key must be correctly ordered in between that child's" +
                    " left and right keys");
        }

        // 向后或向前移动条目以填充空槽位并为新条目腾出空间
        // 同时保持条目的有序性
        int goodSlot = -1;
        if (emptySlot < lessOrEqKey) {
            for (int i = emptySlot; i < lessOrEqKey; i++) {
                moveEntry(i + 1, i);
            }
            goodSlot = lessOrEqKey;
        } else {
            for (int i = emptySlot; i > lessOrEqKey + 1; i--) {
                moveEntry(i - 1, i);
            }
            goodSlot = lessOrEqKey + 1;
        }

        // 将新条目插入到排序顺序中的正确位置
        markSlotUsed(goodSlot, true);
        Debug.log(1, "BTreeLeafPage.insertEntry: new entry, tableId = %d pageId = %d slotId = %d", pid.getTableId(), pid.getPageNumber(), goodSlot);
        keys[goodSlot] = e.getKey();
        children[goodSlot] = e.getRightChild().getPageNumber();
        e.setRecordId(new RecordId(pid, goodSlot));
    }

    /**
     * 将一个条目从一个槽位移动到另一个槽位，并更新相应的头部信息
     */
    private void moveEntry(int from, int to) {
        if (!isSlotUsed(to) && isSlotUsed(from)) {
            markSlotUsed(to, true);
            keys[to] = keys[from];
            children[to] = children[from];
            markSlotUsed(from, false);
        }
    }

    /**
     * 返回当前存储在此页面上的条目（键）数量
     */
    public int getNumEntries() {
        // TODO:这里减一就是减去额外的一个子结点指针槽位bit(在第一个条目Entry的左侧)
        return numSlots - getNumEmptySlots() - 1;
    }

    /**
     * 返回此页面上的空槽位数量，主要返回键槽位的空槽数量
     */
    public int getNumEmptySlots() {
        int cnt = 0;
        // TODO:槽位索引从0开始，但是0槽位代表第一个条目Entry的左侧子结点槽位，所以这里从1开始遍历对应条目Entry是否使用
        for (int i = 1; i < numSlots; i++)
            if (!isSlotUsed(i))
                cnt++;
        return cnt;
    }

    /**
     * 返回与此页面上关联的槽位是否已被使用
     * <p>
     * TODO:
     *  这里可以同时判断对应条目Entry的键槽位和右侧子结点槽位，以及第一个条目的左侧子结点槽位
     *  槽位索引从0开始，具体索引内容如下：
     *    0: 第一个条目Entry的左侧子结点槽位
     *    1: 第一个条目Entry的键槽位，右侧子结点槽位
     *    2: 第二个条目Entry的键槽位，右侧子结点槽位
     *    3: 第三个条目Entry的键槽位，右侧子结点槽位
     *    ...
     */
    public boolean isSlotUsed(int i) {
        int headerbit = i % 8;
        int headerbyte = (i - headerbit) / 8;
        return (header[headerbyte] & (1 << headerbit)) != 0;
    }

    /**
     * 用于填充或清除此页面上槽位的抽象方法
     */
    private void markSlotUsed(int i, boolean value) {
        int headerbit = i % 8;
        int headerbyte = (i - headerbit) / 8;

        Debug.log(1, "BTreeInternalPage.setSlot: setting slot %d to %b", i, value);
        if (value)
            header[headerbyte] |= 1 << headerbit;
        else
            header[headerbyte] &= (0xFF ^ (1 << headerbit));
    }

    /**
     * @return 返回此页面上所有条目的迭代器（在此迭代器上调用remove会抛出UnsupportedOperationException异常）（注意：此迭代器不应返回空槽位中的条目！）
     */
    public Iterator<BTreeEntry> iterator() {
        return new BTreeInternalPageIterator(this);
    }

    /**
     * @return 返回此页面上所有条目的反向迭代器（在此迭代器上调用remove会抛出UnsupportedOperationException异常）（注意：此迭代器不应返回空槽位中的条目！）
     */
    public Iterator<BTreeEntry> reverseIterator() {
        return new BTreeInternalPageReverseIterator(this);
    }

    /**
     * 迭代器使用的受保护方法，用于从此页面获取第i个键
     *
     * @param i - 键的索引
     * @return 第i个键
     * @throws NoSuchElementException
     */
    protected Field getKey(int i) throws NoSuchElementException {
        // 下标为0的键槽位不使用
        if (i <= 0 || i >= keys.length)
            throw new NoSuchElementException();

        try {
            if (!isSlotUsed(i)) {
                Debug.log(1, "BTreeInternalPage.getKey: slot %d in %d:%d is not used", i, pid.getTableId(), pid.getPageNumber());
                return null;
            }

            Debug.log(1, "BTreeInternalPage.getKey: returning key %d", i);
            return keys[i];
        } catch (ArrayIndexOutOfBoundsException e) {
            throw new NoSuchElementException();
        }
    }

    /**
     * 迭代器使用的受保护方法，用于从此页面获取第i个子页面ID
     *
     * @param i - 子页面ID的索引
     * @return 第i个子页面ID
     * @throws NoSuchElementException
     */
    protected BTreePageId getChildId(int i) throws NoSuchElementException {
        if (i < 0 || i >= children.length)
            throw new NoSuchElementException();

        try {
            if (!isSlotUsed(i)) {
                Debug.log(1, "BTreeInternalPage.getChildId: slot %d in %d:%d is not used", i, pid.getTableId(), pid.getPageNumber());
                return null;
            }

            Debug.log(1, "BTreeInternalPage.getChildId: returning child id %d", i);
            return new BTreePageId(pid.getTableId(), children[i], childCategory);
        } catch (ArrayIndexOutOfBoundsException e) {
            throw new NoSuchElementException();
        }
    }
}

/**
 * 辅助类，用于实现BTreeInternalPage上条目的Java迭代器
 */
class BTreeInternalPageIterator implements Iterator<BTreeEntry> {
    int curEntry = 1;
    BTreePageId prevChildId = null;
    BTreeEntry nextToReturn = null;
    final BTreeInternalPage p;

    public BTreeInternalPageIterator(BTreeInternalPage p) {
        this.p = p;
    }

    public boolean hasNext() {
        if (nextToReturn != null) {
            return true;
        }

        try {
            if (prevChildId == null) {
                prevChildId = p.getChildId(0);
                if (prevChildId == null) {
                    return false;
                }
            }

            /**
             * TODO:
             *  可能存在的疑惑:为啥这一段逻辑才有循环
             *  回答:这段代码使用循环是为了跳过空槽位。在B+树内部页面中，可能存在一些未使用的槽位（即isSlotUsed(i)为false的槽位）。
             */
            while (true) {
                /**
                 * TODO:
                 *  这里被curEntry++操作弄迷糊了，没反应过来。
                 *  因为curEntry初始值为1，我开始认为curEntry++操作会先执行curEntry++操作，再执行entry = curEntry操作，这样会跳过第一个条目Entry，所以有点迷糊
                 *  这里的entry = curEntry++可以换成entry = curEntry，curEntry += 1
                 */
                int entry = curEntry++;
                Field key = p.getKey(entry);
                BTreePageId childId = p.getChildId(entry);
                // TODO:空槽位Entry的键和右侧子结点指针都是null，这里需要跳过
                if (key != null && childId != null) {
                    nextToReturn = new BTreeEntry(key, prevChildId, childId);
                    nextToReturn.setRecordId(new RecordId(p.pid, entry));
                    prevChildId = childId;
                    return true;
                }
            }
        } catch (NoSuchElementException e) {
            return false;
        }
    }

    public BTreeEntry next() {
        BTreeEntry next = nextToReturn;

        if (next == null) {
            if (hasNext()) {
                next = nextToReturn;
                nextToReturn = null;
                return next;
            } else
                throw new NoSuchElementException();
        } else {
            nextToReturn = null;
            return next;
        }
    }

    public void remove() {
        throw new UnsupportedOperationException();
    }
}

/**
 * 辅助类，用于以反向顺序实现BTreeInternalPage上条目的Java迭代器。
 */
class BTreeInternalPageReverseIterator implements Iterator<BTreeEntry> {
    int curEntry;
    BTreePageId nextChildId = null;
    BTreeEntry nextToReturn = null;
    final BTreeInternalPage p;

    public BTreeInternalPageReverseIterator(BTreeInternalPage p) {
        this.p = p;
        this.curEntry = p.getMaxEntries();
        while (!p.isSlotUsed(curEntry) && curEntry > 0) {
            --curEntry;
        }
    }

    public boolean hasNext() {
        if (nextToReturn != null)
            return true;

        try {
            if (nextChildId == null) {
                nextChildId = p.getChildId(curEntry);
                if (nextChildId == null) {
                    return false;
                }
            }
            while (true) {
                int entry = curEntry--;
                Field key = p.getKey(entry);
                BTreePageId childId = p.getChildId(entry - 1);
                if (key != null && childId != null) {
                    nextToReturn = new BTreeEntry(key, childId, nextChildId);
                    nextToReturn.setRecordId(new RecordId(p.pid, entry));
                    nextChildId = childId;
                    return true;
                }
            }
        } catch (NoSuchElementException e) {
            return false;
        }
    }

    public BTreeEntry next() {
        BTreeEntry next = nextToReturn;

        if (next == null) {
            if (hasNext()) {
                next = nextToReturn;
                nextToReturn = null;
                return next;
            } else
                throw new NoSuchElementException();
        } else {
            nextToReturn = null;
            return next;
        }
    }

    public void remove() {
        throw new UnsupportedOperationException();
    }
}