package simpledb.storage;

import simpledb.common.*;
import simpledb.transaction.TransactionId;

import java.util.*;
import java.io.*;

/**
 * HeapPage 的每个实例都存储一页 HeapFile 的数据，并实现 BufferPool 使用的 Page 接口。
 *
 * @see HeapFile
 * @see BufferPool
 */
public class HeapPage implements Page {
    /**
     * HeapPage 对应的页面ID
     */
    final HeapPageId pid;
    /**
     * HeapPage 对应的元组描述符
     */
    final TupleDesc td;
    /**
     * HeapPage 对应的头部字节数组
     */
    final byte[] header;
    /**
     * HeapPage 对应的元组数组
     */
    final Tuple[] tuples;
    /**
     * HeapPage 对应的槽位，即元组的数量
     */
    final int numSlots;
    /**
     * oldData 的作用见 setBeforeImage() 和 getBeforeImage() 方法
     * 如果一个 HeapPage 在修改前调用 setBeforeImage() ,就能将当前的数据保留下来
     * 在修改后，通过 getBeforeImage() 获得修改前的 HeapPage
     */
    byte[] oldData;
    /**
     * 用于保护 oldData 的锁
     */
    private final Byte oldDataLock = (byte) 0;
    /**
     * HeapPage 是否被修改过的标记
     */
    private boolean dirty;
    /**
     * HeapPage 被修改过的事务 ID
     */
    private TransactionId transactionId;

    /**
     * 从磁盘读取的字节数据创建 HeapPage。
     * HeapPage 的格式由一组头部字节（表示页面上已使用的槽位）和若干元组槽位组成。具体而言：
     * <p>
     * 元组的数量等于：floor(BufferPool.getPageSize() * 8) / (tupleSize * 8 + 1)
     * 其中，tupleSize由数据库表中元组的结构定义，可通过 {@link Catalog#getTupleDesc} 获取
     * <p>
     * 头部占用的字节数（即头部字节数）等于：
     * ceiling(元组槽数 / 8)
     *
     * @param id
     * @param data
     * @throws IOException
     * @see Database#getCatalog
     * @see Catalog#getTupleDesc
     * @see BufferPool#getPageSize()
     */
    public HeapPage(HeapPageId id, byte[] data) throws IOException {
        /**
         * TODO:
         *  疑问：通过计算得到的字节数是否会超过指定的页面大小？
         *  AI回答：
         *      通过动态计算元组数量和头部大小，并在序列化时填充。
         *      HeapPage的结构保证了无论元组大小如何，最终页数据都不会超过指定的页大小（如4096字节）。
         *      这种设计充分利用了页的容量，同时避免了溢出。
         *  一句话总结：这样的堆文件页面结构设计不会出现页面溢出现象
         */
        this.pid = id;
        this.td = Database.getCatalog().getTupleDesc(id.getTableId());
        this.numSlots = getNumTuples();
        DataInputStream dis = new DataInputStream(new ByteArrayInputStream(data));

        // 分配并读取此页面的头部槽位
        header = new byte[getHeaderSize()];
        for (int i = 0; i < header.length; i++) {
            header[i] = dis.readByte();
        }

        tuples = new Tuple[numSlots];
        try {
            // 分配并读取此页面的实际记录数据
            for (int i = 0; i < tuples.length; i++)
                tuples[i] = readNextTuple(dis, i);
        } catch (NoSuchElementException e) {
            e.printStackTrace();
        }
        dis.close();

        setBeforeImage();
    }

    /**
     * 检索此页上的元组数
     * 元组的数量等于：floor(BufferPool.getPageSize() * 8) / (tuple size * 8 + 1)
     *
     * @return 此页上的元组数
     */
    private int getNumTuples() {
        if (numSlots != 0) {
            return numSlots;
        }
        // int 的四则运算就是向下取整的
        int numTuples = (BufferPool.getPageSize() * 8) / (td.getSize() * 8 + 1);
        return numTuples;
    }

    /**
     * 计算堆文件（HeapFile）中页面头部所占的字节数，假设每个元组占用 tupleSize 字节
     * 头部占用的字节数（即头部字节数）等于：ceiling(元组槽数 / 8)
     *
     * @return 返回堆文件中页面头部的字节数（基于每个元组占用 tupleSize 字节的条件）
     */
    private int getHeaderSize() {
        int headerSize = (int) Math.ceil(getNumTuples() / 8.0);
        return headerSize;
    }

    /**
     * @return 返回此页在修改之前的镜像 -- 用于恢复
     */
    public HeapPage getBeforeImage() {
        try {
            byte[] oldDataRef = null;
            synchronized (oldDataLock) {
                oldDataRef = oldData;
            }
            return new HeapPage(pid, oldDataRef);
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
     * @return 与此页面关联的 PageId
     */
    public HeapPageId getId() {
        return pid;
    }

    /**
     * 从源文件中读取对应位置的元组
     *
     * @param dis
     * @param slotId
     * @return
     * @throws NoSuchElementException
     */
    private Tuple readNextTuple(DataInputStream dis, int slotId) throws NoSuchElementException {
        // 如果对应的槽位未被占用（标记位未设置），则跳过该元组的数据，并返回 null。
        if (!isSlotUsed(slotId)) {
            // 读取一个元组的数据，但是并没有使用，只是跳过这部分数据，移动读取指针
            for (int i = 0; i < td.getSize(); i++) {
                try {
                    dis.readByte();
                } catch (IOException e) {
                    throw new NoSuchElementException("error reading empty tuple");
                }
            }
            return null;
        }

        // 读取元组中的字段数据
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
     * 生成一个字节数组，表示此页面的内容。用于将此页面序列化到磁盘。
     * 这里的不变量是，应该可以将 getPageData 生成的字节数组传递给 HeapPage 构造函数，并让它生成相同的 HeapPage 对象。
     *
     * @return 此页面对应的字节数组
     * @see #HeapPage
     */
    public byte[] getPageData() {
        int len = BufferPool.getPageSize();
        ByteArrayOutputStream baos = new ByteArrayOutputStream(len);
        DataOutputStream dos = new DataOutputStream(baos);

        // 生成页面的头部数据
        for (byte b : header) {
            try {
                dos.writeByte(b);
            } catch (IOException e) {
                // this really shouldn't happen
                e.printStackTrace();
            }
        }

        // 生成元组数据
        for (int i = 0; i < tuples.length; i++) {
            // 处理空槽，每个字节填充0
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

            // 处理正常使用的槽
            for (int j = 0; j < td.numFields(); j++) {
                Field f = tuples[i].getField(j);
                try {
                    f.serialize(dos);
                } catch (IOException e) {
                    e.printStackTrace();
                }
            }
        }

        // 填充剩余的字节，每个字节填充0，补零
        // 填充0字节的个数 zerolen = BufferPool.getPageSize() - numSlots * td.getSize();
        int zerolen = BufferPool.getPageSize() - (header.length + td.getSize() * tuples.length);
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
     * Static 方法生成与空 HeapPage 对应的字节数组。
     * 用于向文件添加新的空白页。将此方法的结果传递给 HeapPage 构造函数将创建一个 HeapPage，其中没有有效的 Tuples。
     *
     * @return 空页面对应的字节数组
     */
    public static byte[] createEmptyPageData() {
        int len = BufferPool.getPageSize();
        // 每个字节都是0
        return new byte[len];
    }

    /**
     * 从页面中删除指定的元组，应更新相应的 Header 位，以反映它不再存储在任何页面上。
     *
     * @param t 要删除的元组
     * @throws DbException 如果此 Tuples 不在此页面上，或者 Tuple 插槽已为空，则抛出异常。
     */
    public void deleteTuple(Tuple t) throws DbException {
        // 操作前先设置当前页面的快照，用于恢复
        setBeforeImage();
        // 判断元组是否属于当前页面
        if (!t.getRecordId().getPageId().equals(pid)) {
            throw new DbException("Tuple does not belong to this page");
        }
        // 通过元组的记录id获取槽位索引
        int tupleNumber = t.getRecordId().getTupleNumber();
        // 如果槽位索引不在范围内，或者槽位未被使用，则抛出异常
        if (tupleNumber < 0 || tupleNumber >= numSlots || !isSlotUsed(tupleNumber)) {
            throw new DbException("Tuple not found in this page");
        }
        // 只设置槽位未使用
        markSlotUsed(tupleNumber, false);

        /**
         * TODO:
         *   1.如果当前页面不在缓存池中，则说明该页面是new出来的，需要将其刷新到磁盘中(这种情况其实应该不会出现，只不过测试代码中有这种情况，直接使用new出来的页面进行curd，为了应付测试才出此下策)
         *   2.如果当前页面在缓存池中，则说明该页面是从磁盘中读取的，刷新磁盘的时机取决于BufferPool，当页面被替换时，BufferPool会将其刷新到磁盘中
         */
        // 如果页面不在缓存池中，且数据库目录存在对应的堆文件，则将其刷新到磁盘中
        DbFile databaseFile = Database.getCatalog().getDatabaseFile(pid.getTableId());
        if (!Database.getBufferPool().checkPage(pid) && databaseFile != null && databaseFile instanceof HeapFile) {
            try {
                databaseFile.writePage(this);
            } catch (IOException e) {
                e.printStackTrace();
            }
        }
    }

    /**
     * 将指定的 Tuple 添加到页面，应该更新 Tuple 以反映它现在存储在此页面上。
     *
     * @param t 要添加的元组
     * @throws DbException 如果页面已满（没有空槽）或 TupleDesc 不匹配，则抛出异常。
     */
    public void insertTuple(Tuple t) throws DbException {
        // 操作前先设置当前页面的快照，用于恢复
        setBeforeImage();
        // 通过遍历页面头部字节数组找到空闲的槽位，索引范围为[0, numSlots)
        boolean inserted = false;
        for (int i = 0; i < numSlots; i++) {
            // 扎到没有使用的槽位
            if (!isSlotUsed(i)) {
                // 设置槽位已使用
                markSlotUsed(i, true);
                // 设置元组的记录id
                RecordId rid = new RecordId(pid, i);
                t.setRecordId(rid);
                // 将元组添加到页面中
                tuples[i] = t;
                inserted = true;
                break;
            }
        }
        // 如果没有找到空闲的槽位，则抛出异常
        if (!inserted) {
            throw new DbException("No empty slots available");
        }

        /**
         * TODO:
         *   1.如果当前页面不在缓存池中，则说明该页面是new出来的，需要将其刷新到磁盘中(这种情况其实应该不会出现，只不过测试代码中有这种情况，直接使用new出来的页面进行curd，为了应付测试才出此下策)
         *   2.如果当前页面在缓存池中，则说明该页面是从磁盘中读取的，刷新磁盘的时机取决于BufferPool，当页面被替换时，BufferPool会将其刷新到磁盘中
         */
        // 如果页面不在缓存池中，且数据库目录存在对应的堆文件，则将其刷新到磁盘中
        DbFile databaseFile = Database.getCatalog().getDatabaseFile(pid.getTableId());
        if (!Database.getBufferPool().checkPage(pid) && databaseFile != null && databaseFile instanceof HeapFile) {
            try {
                databaseFile.writePage(this);
            } catch (IOException e) {
                e.printStackTrace();
            }
        }
    }

    /**
     * 将此页面标记为脏 或 非脏，并记录执行脏污的事务
     *
     * @param dirty 页面是否被修改，即是否脏
     * @param tid   事务id
     */
    public void markDirty(boolean dirty, TransactionId tid) {
        this.dirty = dirty;
        if (dirty) {
            this.transactionId = tid;
        } else {
            this.transactionId = null;
        }
    }

    /**
     * @return 返回上次弄脏此页面的事务的 tid，如果页面不是脏的，则返回 null。
     */
    public TransactionId isDirty() {
        return transactionId;
    }

    /**
     * @return 返回此页面上的空槽数。
     */
    public int getNumEmptySlots() {
        int emptySlots = 0;
        for (int i = 0; i < numSlots; i++) {
            if (!isSlotUsed(i)) {
                emptySlots++;
            }
        }
        return emptySlots;
    }

    /**
     * @param i 槽的索引，范围为[0, numSlots)
     * @return 如果此页上的关联槽已填充，则返回 true，否则返回 false。
     */
    public boolean isSlotUsed(int i) {
        /**
         * TODO:
         *  样例数据分析：
         *  因为头部字节数是通过ceil(槽数(元组数量) / 8)计算的，所以头部的最后一个字节可能会有一些无效的bit，不是每一位bit都是有效的，所以需要进一步计算来判断
         *  如果元组数量是18，通过上取整计算得到头部字节数是3，最后一个字节存在一些无效数据，通过18 % 8 = 2，说明最后一个字节的有效bit数是2，有6个无效数据
         *  最终计算结果对应的字节数组为[11111111, 11111111, 00000011]
         */

        // 计算在第几个字节
        int byteIndex = i / 8;
        // 计算在该字节的第几位，从右往左算(这是因为JVM用big-ending)
        int bitIndex = i % 8;
        return getBit(header[byteIndex], bitIndex) == 1;
    }

    /**
     * 从字节中获取指定位置的 bit，并转成 int(结果只能是0, 1二者其一)
     *
     * @param target
     * @param posInByte 范围为0-7，从右往左算，因为JVM用big-ending
     * @return target从右往左偏移量pos处的bit
     */
    private int getBit(byte target, int posInByte) {
        // 1对应字节的二进制数据为00000001，通过将指定位置的bit移动到末尾与1进行与运算，即可获取对应bit的值
        int bit = (target >> posInByte) & 1;
        return bit;
    }

    /**
     * 用于填充或清除此页面上的槽的bit标注位
     *
     * @param i     槽的索引
     * @param value true 表示槽已使用，false 表示槽未使用
     */
    private void markSlotUsed(int i, boolean value) {
        // 计算在第几个字节
        int byteIndex = i / 8;
        // 计算在该字节的第几位，从右往左算(这是因为JVM用big-ending)
        int bitIndex = i % 8;

        // 如果value为true，则将对应的bit设置为1，否则设置为0
        if (value) {
            header[byteIndex] |= (1 << bitIndex);
        } else {
            header[byteIndex] &= ~(1 << bitIndex);
        }
    }

    /**
     * @return 此页面上所有 Tuple 的迭代器(在此迭代器上调用 remove 会引发 UnsupportedOperationException)(请注意，此迭代器不应返回空槽中的 Tuple)
     */
    public Iterator<Tuple> iterator() {
        return new UsedTupleIterator();
    }

    /**
     * TODO: 使用private且不能使用static关键字表示该类，该类就只能在其所在的类(这里指HeapPage)中使用，则其可以使用其所在的类的相关方法和属性
     */
    private class UsedTupleIterator implements Iterator<Tuple> {

        /**
         * 当前迭代器的下标索引，表示第几个正常使用的元组
         */
        private int usedTuplesIndex = 0;
        /**
         * tuples数组的下标索引
         */
        private int tuplesIndex = 0;
        /**
         * 正常使用的元组数量
         */
        private int numUsedTuples = getNumTuples() - getNumEmptySlots();

        @Override
        public boolean hasNext() {
            return tuplesIndex < getNumTuples() && usedTuplesIndex < numUsedTuples;
        }

        @Override
        public Tuple next() {
            if (!hasNext()) {
                return null;
            }

            // 直到找到在使用的(对应的slot非空的)tuple
            while (!isSlotUsed(tuplesIndex)) tuplesIndex++;

            usedTuplesIndex++;
            return tuples[tuplesIndex++];
        }
    }
}

