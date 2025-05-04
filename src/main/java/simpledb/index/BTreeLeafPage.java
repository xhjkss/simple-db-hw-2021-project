package simpledb.index;

import simpledb.common.Catalog;
import simpledb.common.Database;
import simpledb.common.DbException;
import simpledb.common.Debug;
import simpledb.common.Type;
import simpledb.execution.Predicate;
import simpledb.storage.*;

import java.util.*;
import java.io.*;

/**
 * BTreeLeafPage的每个实例存储BTreeFile的一个页面的数据，并实现了被BufferPool使用的Page接口。
 *
 * @see BTreeFile
 * @see BufferPool
 */
public class BTreeLeafPage extends BTreePage {
    private final byte[] header;
    private final Tuple[] tuples;
    private final int numSlots;

    // 左兄弟叶子节点页面的页号，如果没有就是0
    private int leftSibling;
    // 右兄弟叶子节点页面的页号，如果没有就是0
    private int rightSibling;

    public void checkRep(int fieldid, Field lowerBound, Field upperBound, boolean checkoccupancy, int depth) {
        Field prev = lowerBound;
        assert (this.getId().pgcateg() == BTreePageId.LEAF);

        Iterator<Tuple> it = this.iterator();
        while (it.hasNext()) {
            Tuple t = it.next();
            assert (null == prev || prev.compare(Predicate.Op.LESS_THAN_OR_EQ, t.getField(fieldid)));
            prev = t.getField(fieldid);
            assert (t.getRecordId().getPageId().equals(this.getId()));
        }

        assert null == upperBound || null == prev || (prev.compare(Predicate.Op.LESS_THAN_OR_EQ, upperBound));

        assert !checkoccupancy || depth <= 0 || (getNumTuples() >= getMaxTuples() / 2);
    }

    /**
     * 从磁盘读取的一组字节数据创建BTreeLeafPage。
     * BTreeLeafPage的格式包括一组表示页面中使用中槽位的头部字节，若干元组槽位，以及用于父节点和兄弟节点指针的额外字节。
     * 具体来说，元组的数量等于：
     * <p>
     * floor((BufferPool.getPageSize()*8 - 额外字节数*8) / (元组大小 * 8 + 1))
     * <p>
     * 其中元组大小是指该数据库表中元组的大小，可以通过{@link Catalog#getTupleDesc}来确定。
     * 8位头部字的数量等于：
     * <p>
     * ceiling(元组槽位数 / 8)
     * <p>
     *
     * @param id   - 该页面的ID
     * @param data - 该页面的原始数据
     * @param key  - 索引所基于的字段
     * @see Database#getCatalog
     * @see Catalog#getTupleDesc
     * @see BufferPool#getPageSize()
     */
    public BTreeLeafPage(BTreePageId id, byte[] data, int key) throws IOException {
        super(id, key);
        this.numSlots = getMaxTuples();
        DataInputStream dis = new DataInputStream(new ByteArrayInputStream(data));

        // 读取父节点和兄弟节点指针
        try {
            Field f = Type.INT_TYPE.parse(dis);
            this.parent = ((IntField) f).getValue();
        } catch (java.text.ParseException e) {
            e.printStackTrace();
        }

        try {
            Field f = Type.INT_TYPE.parse(dis);
            this.leftSibling = ((IntField) f).getValue();
        } catch (java.text.ParseException e) {
            e.printStackTrace();
        }

        try {
            Field f = Type.INT_TYPE.parse(dis);
            this.rightSibling = ((IntField) f).getValue();
        } catch (java.text.ParseException e) {
            e.printStackTrace();
        }

        // 分配并读取此页面的头部槽位
        header = new byte[getHeaderSize()];
        for (int i = 0; i < header.length; i++)
            header[i] = dis.readByte();

        tuples = new Tuple[numSlots];
        try {
            // 分配并读取此页面的实际记录
            for (int i = 0; i < tuples.length; i++)
                tuples[i] = readNextTuple(dis, i);
        } catch (NoSuchElementException e) {
            e.printStackTrace();
        }
        dis.close();

        setBeforeImage();
    }

    /**
     * 获取此页面可以容纳的最大元组数量。
     */
    public int getMaxTuples() {
        // TODO:bitsPerTupleIncludingHeader:一个元组，一个槽位bit
        int bitsPerTupleIncludingHeader = td.getSize() * 8 + 1;
        // TODO:extraBits：左兄弟指针、右兄弟指针、父指针
        int extraBits = 3 * INDEX_SIZE * 8;
        return (BufferPool.getPageSize() * 8 - extraBits) / bitsPerTupleIncludingHeader;
    }

    /**
     * 计算在BTreeFile中一个页面的头部所占用的字节数，其中每个元组占用tupleSize字节
     */
    private int getHeaderSize() {
        int tuplesPerPage = getMaxTuples();
        int hb = (tuplesPerPage / 8);
        if (hb * 8 < tuplesPerPage) hb++;
        return hb;
    }

    /**
     * 返回此页面在修改之前的视图 -- 用于数据恢复
     */
    public BTreeLeafPage getBeforeImage() {
        try {
            byte[] oldDataRef = null;
            synchronized (oldDataLock) {
                oldDataRef = oldData;
            }
            return new BTreeLeafPage(pid, oldDataRef, keyField);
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
     * 从源文件中读取元组。
     */
    private Tuple readNextTuple(DataInputStream dis, int slotId) throws NoSuchElementException {
        // 如果关联的位未设置，向前读取到下一个元组，并返回null。
        if (!isSlotUsed(slotId)) {
            for (int i = 0; i < td.getSize(); i++) {
                try {
                    dis.readByte();
                } catch (IOException e) {
                    throw new NoSuchElementException("error reading empty tuple");
                }
            }
            return null;
        }

        // 读取元组中的字段
        Tuple t = new Tuple(td);
        RecordId rid = new RecordId(pid, slotId);
        t.setRecordId(rid);
        try {
            for (int j = 0; j < td.numFields(); j++) {
                Field f = td.getFieldType(j).parse(dis);
                t.setField(j, f);
            }
        } catch (java.text.ParseException e) {
            e.printStackTrace();
            throw new NoSuchElementException("parsing error!");
        }

        return t;
    }

    /**
     * 生成一个表示此页面内容的字节数组。
     * 用于将此页面序列化到磁盘。
     * <p>
     * 这里的不变量是：将getPageData生成的字节数组传递给BTreeLeafPage构造函数应该能够生成一个完全相同的BTreeLeafPage对象。
     *
     * @return 对应于此页面字节的字节数组
     * @see #BTreeLeafPage
     */
    public byte[] getPageData() {
        int len = BufferPool.getPageSize();
        ByteArrayOutputStream baos = new ByteArrayOutputStream(len);
        DataOutputStream dos = new DataOutputStream(baos);

        // 写出父节点和兄弟节点指针
        try {
            dos.writeInt(parent);

        } catch (IOException e) {
            e.printStackTrace();
        }
        try {
            dos.writeInt(leftSibling);

        } catch (IOException e) {
            e.printStackTrace();
        }
        try {
            dos.writeInt(rightSibling);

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

        // 创建元组
        for (int i = 0; i < tuples.length; i++) {
            // 空槽位
            if (!isSlotUsed(i)) {
                for (int j = 0; j < td.getSize(); j++) {
                    try {
                        dos.writeByte(0);
                    } catch (IOException e) {
                        e.printStackTrace();
                    }

                }
                continue;
            }

            // 非空槽位
            for (int j = 0; j < td.numFields(); j++) {
                Field f = tuples[i].getField(j);
                try {
                    f.serialize(dos);

                } catch (IOException e) {
                    e.printStackTrace();
                }
            }
        }

        // 填充
        int zerolen = BufferPool.getPageSize() - (header.length + td.getSize() * tuples.length + 3 * INDEX_SIZE); //- numSlots * td.getSize();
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
     * 从页面中删除指定的元组；该元组应该被更新以反映它不再存储在任何页面上。
     *
     * @param t 要删除的元组
     * @throws DbException 如果此元组不在此页面上，或元组槽位已经是空的。
     */
    public void deleteTuple(Tuple t) throws DbException {
        RecordId rid = t.getRecordId();
        if (rid == null)
            throw new DbException("tried to delete tuple with null rid");
        if ((rid.getPageId().getPageNumber() != pid.getPageNumber()) || (rid.getPageId().getTableId() != pid.getTableId()))
            throw new DbException("tried to delete tuple on invalid page or table");
        if (!isSlotUsed(rid.getTupleNumber()))
            throw new DbException("tried to delete null tuple.");
        markSlotUsed(rid.getTupleNumber(), false);
        t.setRecordId(null);
    }

    /**
     * 将指定的元组添加到页面中，使所有记录保持有序；
     * 该元组应该被更新以反映它现在存储在此页面上。
     *
     * @param t 要添加的元组
     * @throws DbException 如果页面已满（没有空槽位）或元组描述不匹配。
     */
    public void insertTuple(Tuple t) throws DbException {
        if (!t.getTupleDesc().equals(td))
            throw new DbException("type mismatch, in addTuple");

        // 查找第一个空槽位
        int emptySlot = -1;
        for (int i = 0; i < numSlots; i++) {
            if (!isSlotUsed(i)) {
                emptySlot = i;
                break;
            }
        }

        if (emptySlot == -1)
            throw new DbException("called addTuple on page with no empty slots.");

        // 查找小于或等于要插入的键的最后一个键
        int lessOrEqKey = -1;
        Field key = t.getField(keyField);
        for (int i = 0; i < numSlots; i++) {
            if (isSlotUsed(i)) {
                if (tuples[i].getField(keyField).compare(Predicate.Op.LESS_THAN_OR_EQ, key))
                    lessOrEqKey = i;
                else
                    break;
            }
        }

        // 向前或向后移动记录以填充空槽位并为新记录腾出空间
        // 同时保持记录的有序性
        int goodSlot = -1;
        if (emptySlot < lessOrEqKey) {
            for (int i = emptySlot; i < lessOrEqKey; i++) {
                moveRecord(i + 1, i);
            }
            goodSlot = lessOrEqKey;
        } else {
            for (int i = emptySlot; i > lessOrEqKey + 1; i--) {
                moveRecord(i - 1, i);
            }
            goodSlot = lessOrEqKey + 1;
        }

        // 将新记录插入到有序排列中的正确位置
        markSlotUsed(goodSlot, true);
        Debug.log(1, "BTreeLeafPage.insertTuple: new tuple, tableId = %d pageId = %d slotId = %d", pid.getTableId(), pid.getPageNumber(), goodSlot);
        RecordId rid = new RecordId(pid, goodSlot);
        t.setRecordId(rid);
        tuples[goodSlot] = t;
    }

    /**
     * 将记录从一个槽位移动到另一个槽位，并更新相应的头部信息和记录ID
     */
    private void moveRecord(int from, int to) {
        if (!isSlotUsed(to) && isSlotUsed(from)) {
            markSlotUsed(to, true);
            RecordId rid = new RecordId(pid, to);
            tuples[to] = tuples[from];
            tuples[to].setRecordId(rid);
            markSlotUsed(from, false);
        }
    }

    /**
     * 获取此页面左侧兄弟节点的ID
     *
     * @return 左侧兄弟节点的ID
     */
    public BTreePageId getLeftSiblingId() {
        if (leftSibling == 0) {
            return null;
        }
        return new BTreePageId(pid.getTableId(), leftSibling, BTreePageId.LEAF);
    }

    /**
     * 获取此页面右侧兄弟节点的ID
     *
     * @return 右侧兄弟节点的ID
     */
    public BTreePageId getRightSiblingId() {
        if (rightSibling == 0) {
            return null;
        }
        return new BTreePageId(pid.getTableId(), rightSibling, BTreePageId.LEAF);
    }

    /**
     * 设置此页面的左侧兄弟节点ID
     *
     * @param id - 新的左侧兄弟节点ID
     * @throws DbException 如果ID无效
     */
    public void setLeftSiblingId(BTreePageId id) throws DbException {
        if (id == null) {
            leftSibling = 0;
        } else {
            if (id.getTableId() != pid.getTableId()) {
                throw new DbException("table id mismatch in setLeftSiblingId");
            }
            if (id.pgcateg() != BTreePageId.LEAF) {
                throw new DbException("leftSibling must be a leaf node");
            }
            leftSibling = id.getPageNumber();
        }
    }

    /**
     * 设置此页面的右侧兄弟节点ID
     *
     * @param id - 新的右侧兄弟节点ID
     * @throws DbException 如果ID无效
     */
    public void setRightSiblingId(BTreePageId id) throws DbException {
        if (id == null) {
            rightSibling = 0;
        } else {
            if (id.getTableId() != pid.getTableId()) {
                throw new DbException("table id mismatch in setRightSiblingId");
            }
            if (id.pgcateg() != BTreePageId.LEAF) {
                throw new DbException("rightSibling must be a leaf node");
            }
            rightSibling = id.getPageNumber();
        }
    }

    /**
     * 返回当前存储在此页面上的元组数量
     */
    public int getNumTuples() {
        return numSlots - getNumEmptySlots();
    }

    /**
     * 返回此页面上的空槽位数量。
     */
    public int getNumEmptySlots() {
        int cnt = 0;
        for (int i = 0; i < numSlots; i++)
            if (!isSlotUsed(i))
                cnt++;
        return cnt;
    }

    /**
     * 返回此页面上关联的槽位是否已被使用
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

        Debug.log(1, "BTreeLeafPage.setSlot: setting slot %d to %b", i, value);
        if (value)
            header[headerbyte] |= 1 << headerbit;
        else
            header[headerbyte] &= (0xFF ^ (1 << headerbit));
    }

    /**
     * @return 返回此页面上所有元组的迭代器（在此迭代器上调用remove会抛出UnsupportedOperationException异常）（注意：此迭代器不应返回空槽位中的元组！）
     */
    public Iterator<Tuple> iterator() {
        return new BTreeLeafPageIterator(this);
    }

    /**
     * @return 返回此页面上所有元组的迭代器（在此迭代器上调用remove会抛出UnsupportedOperationException异常）（注意：此迭代器不应返回空槽位中的元组！）
     */
    public Iterator<Tuple> reverseIterator() {
        return new BTreeLeafPageReverseIterator(this);
    }

    /**
     * 由迭代器使用的受保护方法，用于从此页面中获取第i个元组
     *
     * @param i - 元组的索引
     * @return 页面中的第i个元组
     * @throws NoSuchElementException
     */
    Tuple getTuple(int i) throws NoSuchElementException {

        if (i >= tuples.length)
            throw new NoSuchElementException();

        try {
            if (!isSlotUsed(i)) {
                Debug.log(1, "BTreeLeafPage.getTuple: slot %d in %d:%d is not used", i, pid.getTableId(), pid.getPageNumber());
                return null;
            }

            Debug.log(1, "BTreeLeafPage.getTuple: returning tuple %d", i);
            return tuples[i];

        } catch (ArrayIndexOutOfBoundsException e) {
            throw new NoSuchElementException();
        }
    }
}

/**
 * 辅助类，实现了在BTreeLeafPage上遍历元组的Java迭代器。
 */
class BTreeLeafPageIterator implements Iterator<Tuple> {
    int curTuple = 0;
    Tuple nextToReturn = null;
    final BTreeLeafPage p;

    public BTreeLeafPageIterator(BTreeLeafPage p) {
        this.p = p;
    }

    public boolean hasNext() {
        if (nextToReturn != null)
            return true;

        try {
            while (true) {
                nextToReturn = p.getTuple(curTuple++);
                if (nextToReturn != null)
                    return true;
            }
        } catch (NoSuchElementException e) {
            return false;
        }
    }

    public Tuple next() {
        Tuple next = nextToReturn;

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
 * 辅助类，实现了在BTreeLeafPage上反向遍历元组的Java迭代器。
 */
class BTreeLeafPageReverseIterator implements Iterator<Tuple> {
    int curTuple;
    Tuple nextToReturn = null;
    final BTreeLeafPage p;

    public BTreeLeafPageReverseIterator(BTreeLeafPage p) {
        this.p = p;
        this.curTuple = p.getMaxTuples() - 1;
    }

    public boolean hasNext() {
        if (nextToReturn != null)
            return true;

        try {
            while (curTuple >= 0) {
                nextToReturn = p.getTuple(curTuple--);
                if (nextToReturn != null)
                    return true;
            }
            return false;
        } catch (NoSuchElementException e) {
            return false;
        }
    }

    public Tuple next() {
        Tuple next = nextToReturn;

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
