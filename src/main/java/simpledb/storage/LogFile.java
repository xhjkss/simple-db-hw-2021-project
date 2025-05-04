
package simpledb.storage;

import simpledb.common.Database;
import simpledb.transaction.TransactionId;
import simpledb.common.Debug;

import java.io.*;
import java.util.*;
import java.lang.reflect.*;

/*
LogFile实现了SimpleDb的恢复子系统。该类能够根据需要写入不同的日志记录，但调用者有责任确保遵循预写日志和两阶段锁定规则。
<p>
<u> 锁定说明：</u>
<p>

这里的许多方法都是同步的（以防止并发日志写入发生）；BufferPool中的许多方法也是同步的（出于类似原因）。
问题在于BufferPool写入日志记录（在页面刷新时），而日志文件刷新BufferPool页面（在检查点和恢复时），这可能导致死锁。
因此，任何需要访问BufferPool的LogFile操作都不能声明为同步的，并且必须以如下代码块开始：

<p>
<pre>
    synchronized (Database.getBufferPool()) {
       synchronized (this) {

       ...

       }
    }
</pre>
*/

/**
 * <p> 日志文件的格式如下：
 *
 * <ul>
 *
 * <li> 文件的第一个长整型表示最后写入的检查点的偏移量，如果没有检查点则为-1
 *
 * <li> 日志中的所有附加数据都由日志记录组成。日志记录的长度是可变的。
 *
 * <li> 每个日志记录以整型类型和长整型事务ID开始。
 *
 * <li> 每个日志记录以长整型文件偏移量结束，表示日志文件中记录开始的位置。
 *
 * <li> 有五种记录类型：ABORT（中止）、COMMIT（提交）、UPDATE（更新）、BEGIN（开始）和 CHECKPOINT（检查点）
 *
 * <li> ABORT、COMMIT和BEGIN记录不包含额外数据
 *
 * <li> UPDATE记录由两个条目组成，一个是前镜像，一个是后镜像。这些镜像是序列化的Page对象，
 *      可以通过LogFile.readPageData()和LogFile.writePageData()方法访问。参见 {@link LogFile#print()}获取示例。
 *
 * <li> CHECKPOINT记录包含检查点创建时的活动事务及其在磁盘上的第一个日志记录。记录的格式是：
 *      事务数量的整数计数，以及每个活动事务的长整型事务ID和长整型第一条记录偏移量。
 * <p>
 *      TODO：
 *       检查点(checkpoint)在日志文件中的主要作用是优化恢复过程并减少日志文件大小。具体来说：
 *       1.加速恢复过程：当数据库崩溃后重启时，只需要从最近的检查点开始恢复，而不必从日志文件的开头开始。这大大减少了恢复所需的时间。
 *       2.日志截断：检查点允许系统安全地删除旧的日志记录。在logTruncate()方法中可以看到，系统会找出检查点之前所有活跃事务的最早日志记录，然后可以安全地删除更早的记录。
 *       3.记录活跃事务状态：检查点记录了创建时所有未完成事务的ID及其第一条日志记录的位置，这对于恢复过程中确定哪些事务需要回滚或重做非常重要。
 *
 * </ul>
 *
 * <p>
 * TODO:
 *  在数据库中会常见steal和force这两个单词，详解如下:
 *  1.steal/no-steal策略:
 *      steal/no-steal主要决定了磁盘上是否会包含uncommitted的数据。
 *      如果是steal策略，那么此时磁盘上就可能包含uncommitted的数据，因此系统需要记录undo log，以防事务abort时进行回滚（roll-back）。
 *      如果是no steal策略，就表示磁盘上不会存在uncommitted数据，因此无需回滚操作，也就无需记录undo log。
 *  2.force/no-force策略:
 *      force/no-force主要决定了磁盘上是否会不包含已经committed的数据。。
 *      force策略表示事务在committed之后必须将所有更新立刻持久化到磁盘，这样会导致磁盘发生很多小的写操作（更可能是随机写）。
 *      no-force表示事务在committed之后可以不立即持久化到磁盘，这样可以缓存很多的更新批量持久化到磁盘，这样可以降低磁盘操作次数（提升顺序写），但是如果committed之后发生crash，那么此时已经committed的事务数据将会丢失（因为还没有持久化到磁盘），因此系统需要记录redo log，在系统重启时候进行前滚（roll-forward）操作。
 *  3.现状
 *      现在DBMS常用的是steal/no-force策略，因此一般都需要记录redo log和undo log。
 *      这样可以获得较快的运行时性能，代价就是在数据库恢复（recovery）的时候需要做很多的事情，增大了系统重启的时间。
 * <p>
 * 参考链接:https://blog.csdn.net/Singularinty/article/details/80747290
 */
public class LogFile {

    final File logFile;
    private RandomAccessFile raf;
    // 没有调用recover()且没有向日志追加内容
    Boolean recoveryUndecided;

    static final int ABORT_RECORD = 1;
    static final int COMMIT_RECORD = 2;
    static final int UPDATE_RECORD = 3;
    static final int BEGIN_RECORD = 4;
    static final int CHECKPOINT_RECORD = 5;
    static final long NO_CHECKPOINT_ID = -1;

    final static int INT_SIZE = 4;
    final static int LONG_SIZE = 8;

    long currentOffset = -1;

    int totalRecords = 0;

    /**
     * 事务ID到事务在日志文件中第一个记录的偏移量的映射。
     * <p>
     * 事务调用BEGIN时会往map里put一个tid和对应的offset进去。
     * 在事务完成(COMMIT或ABORT)以后会删除这个map里对应的tid的记录。
     */
    final Map<Long, Long> tidToFirstLogRecord = new HashMap<>();

    /**
     * 构造函数。
     * 初始化并使用指定文件作为日志文件的后备存储。
     * 我们目前还不确定调用者是创建全新的数据库（在这种情况下我们应该忽略日志文件），还是最终希望进行恢复（在填充目录后）。
     * 因此，我们延迟做出这个决定：如果有人调用recover()，那么就执行恢复，而如果有人开始添加日志文件条目，那么首先丢弃初始日志文件内容。
     *
     * @param f 日志文件的名称
     */
    public LogFile(File f) throws IOException {
        this.logFile = f;
        raf = new RandomAccessFile(f, "rw");
        recoveryUndecided = true;

        // 安装关闭钩子以在关闭时强制清理
//        Runtime.getRuntime().addShutdownHook(new Thread() {
//            public void run() {
//                shutdown();
//            }
//        });

        /**
         * TODO:
         *  没有任何机制验证指定的日志文件实际上对应于当前目录。
         *  这可能会导致问题，因为我们记录表ID，这些ID可能与当前目录中的表ID匹配，也可能不匹配。
         */
    }

    /**
     * 追加一条日志记录。
     * <p>
     * 如果数据库未决定恢复，则截断日志
     */
    void preAppend() throws IOException {
        // 日志记录数加一
        totalRecords++;
        // 如果数据库未决定恢复，则截断日志
        if (recoveryUndecided) {
            recoveryUndecided = false;
            raf.seek(0);
            raf.setLength(0);
            raf.writeLong(NO_CHECKPOINT_ID);
            raf.seek(raf.length());
            currentOffset = raf.getFilePointer();
        }
    }

    public synchronized int getTotalRecords() {
        return totalRecords;
    }

    /**
     * 为指定的tid写入中止记录到日志，强制日志写入磁盘，并执行回滚操作
     *
     * @param tid 正在中止的事务
     */
    public void logAbort(TransactionId tid) throws IOException {
        // 验证当前事务是否活跃
        if (!tidToFirstLogRecord.containsKey(tid.getId())) {
            return;
        }
        // 必须在继续之前获取缓冲池锁，因为这会调用回滚
        synchronized (Database.getBufferPool()) {
            synchronized (this) {
                Debug.log("ABORT");
                // 日志记录数加一
                preAppend();
                // 事务中止，则需要进行回滚
                rollback(tid);
                // 写入中止记录
                raf.writeInt(ABORT_RECORD);
                raf.writeLong(tid.getId());
                raf.writeLong(currentOffset);
                currentOffset = raf.getFilePointer();
                force();
                // 事务终止时删除map中的记录
                tidToFirstLogRecord.remove(tid.getId());
            }
        }
    }

    /**
     * 为指定的tid写入提交记录到磁盘，并强制日志写入磁盘。
     *
     * @param tid 正在提交的事务。
     */
    public synchronized void logCommit(TransactionId tid) throws IOException {
        // 验证当前事务是否活跃
        if (!tidToFirstLogRecord.containsKey(tid.getId())) {
            return;
        }
        Debug.log("COMMIT " + tid.getId());
        // 日志记录数加一
        preAppend();
        // 写入提交记录
        raf.writeInt(COMMIT_RECORD);
        raf.writeLong(tid.getId());
        raf.writeLong(currentOffset);
        currentOffset = raf.getFilePointer();
        force();
        tidToFirstLogRecord.remove(tid.getId());
    }

    /**
     * 为指定的tid和页面写入UPDATE记录到磁盘（提供前镜像和后镜像）。
     *
     * @param tid    执行写入的事务
     * @param before 页面的前镜像
     * @param after  页面的后镜像
     * @see Page#getBeforeImage
     */
    public synchronized void logWrite(TransactionId tid, Page before, Page after) throws IOException {
        Debug.log("WRITE, offset = " + raf.getFilePointer());
        // 日志记录数加一
        preAppend();
        /**
         * 更新记录包含:
         * 记录类型
         * 事务id
         * 前页面数据（参见writePageData）
         * 后页面数据
         * 开始偏移量
         */
        // 写入日志
        raf.writeInt(UPDATE_RECORD);
        raf.writeLong(tid.getId());
        writePageData(raf, before);
        writePageData(raf, after);
        raf.writeLong(currentOffset);
        currentOffset = raf.getFilePointer();
        Debug.log("WRITE OFFSET = " + currentOffset);
    }

    /**
     * 向日志文件写入页面数据
     *
     * @param raf 日志文件对应的随机访问文件
     * @param p   要写入的页面
     */
    void writePageData(RandomAccessFile raf, Page p) throws IOException {
        /**
         * 写入的页面数据格式如下：
         * 页面类名
         * 页面ID类名
         * 页面ID据长度
         * 页面ID数据
         * 页面数据长度
         * 页面数据
         */
        // 获取页面id
        PageId pid = p.getId();
        // 获取页面类名
        String pageClassName = p.getClass().getName();
        // 获取页面ID类名
        String idClassName = pid.getClass().getName();
        // 获取页面ID数据
        int[] pageInfo = pid.serialize();
        // 获取页面数据
        byte[] pageData = p.getPageData();

        // 写入数据
        // TODO:写入类名是调用的writeUTF()方法
        raf.writeUTF(pageClassName);
        raf.writeUTF(idClassName);
        raf.writeInt(pageInfo.length);
        for (int j : pageInfo) {
            raf.writeInt(j);
        }
        raf.writeInt(pageData.length);
        raf.write(pageData);
        Debug.log("WROTE PAGE DATA, CLASS = " + pageClassName + ", table = " + pid.getTableId() + ", page = " + pid.getPageNumber());
    }

    /**
     * 从日志文件中读取页面数据
     *
     * @param raf 日志文件对应的随机访问文件
     * @return 读取的页面
     */
    Page readPageData(RandomAccessFile raf) throws IOException {
        /**
         * 读取的页面数据格式如下：
         * 页面类名
         * 页面ID类名
         * 页面ID据长度
         * 页面ID数据
         * 页面数据长度
         * 页面数据
         */
        PageId pid;
        Page newPage = null;

        // TODO:读取类名是调用的readUTF()方法
        String pageClassName = raf.readUTF();
        String idClassName = raf.readUTF();

        try {
            Class<?> idClass = Class.forName(idClassName);
            Class<?> pageClass = Class.forName(pageClassName);

            Constructor<?>[] idConsts = idClass.getDeclaredConstructors();
            int numIdArgs = raf.readInt();
            Object[] idArgs = new Object[numIdArgs];
            for (int i = 0; i < numIdArgs; i++) {
                idArgs[i] = raf.readInt();
            }
            pid = (PageId) idConsts[0].newInstance(idArgs);

            Constructor<?>[] pageConsts = pageClass.getDeclaredConstructors();
            int pageSize = raf.readInt();

            byte[] pageData = new byte[pageSize];
            raf.read(pageData); //read before image

            Object[] pageArgs = new Object[2];
            pageArgs[0] = pid;
            pageArgs[1] = pageData;

            newPage = (Page) pageConsts[0].newInstance(pageArgs);

            Debug.log("READ PAGE OF TYPE " + pageClassName + ", table = " + newPage.getId().getTableId() + ", page = " + newPage.getId().getPageNumber());
        } catch (ClassNotFoundException | InvocationTargetException | IllegalAccessException |
                 InstantiationException e) {
            e.printStackTrace();
            throw new IOException();
        }
        return newPage;

    }

    /**
     * 为指定的事务写入BEGIN记录
     *
     * @param tid 正在开始的事务
     */
    public synchronized void logXactionBegin(TransactionId tid) throws IOException {
        Debug.log("BEGIN");
        if (tidToFirstLogRecord.get(tid.getId()) != null) {
            System.err.print("logXactionBegin: already began this tid\n");
            throw new IOException("double logXactionBegin()");
        }
        // 日志记录数加一
        preAppend();
        // 写入BEGIN记录
        raf.writeInt(BEGIN_RECORD);
        raf.writeLong(tid.getId());
        raf.writeLong(currentOffset);
        tidToFirstLogRecord.put(tid.getId(), currentOffset);
        currentOffset = raf.getFilePointer();
        Debug.log("BEGIN OFFSET = " + currentOffset);
    }

    /**
     * 对日志进行检查点并写入检查点记录。
     */
    public void logCheckpoint() throws IOException {
        // 确保在继续之前获取缓冲池锁
        synchronized (Database.getBufferPool()) {
            synchronized (this) {
                Debug.log("CHECKPOINT, offset = " + raf.getFilePointer());
                // 日志记录数加一
                preAppend();
                long startCpOffset, endCpOffset;
                Set<Long> keys = tidToFirstLogRecord.keySet();
                Iterator<Long> els = keys.iterator();
                force();
                // 强制将所有页面写入磁盘
                Database.getBufferPool().flushAllPages();
                startCpOffset = raf.getFilePointer();
                // 写入检查点记录
                raf.writeInt(CHECKPOINT_RECORD);
                // 没有事务ID，则写入-1
                raf.writeLong(-1);
                // 写入未完成事务的列表
                // 写入未完成事务的个数
                raf.writeInt(keys.size());
                // 写入未完成事务的tid和其对应第一条日志记录的偏移量
                while (els.hasNext()) {
                    Long key = els.next();
                    Debug.log("WRITING CHECKPOINT TRANSACTION ID: " + key);
                    raf.writeLong(key);
                    Debug.log("WRITING CHECKPOINT TRANSACTION OFFSET: " + tidToFirstLogRecord.get(key));
                    raf.writeLong(tidToFirstLogRecord.get(key));
                }

                // 一旦写入检查点，确保更新日志文件开头的检查点位置
                endCpOffset = raf.getFilePointer();
                raf.seek(0);
                raf.writeLong(startCpOffset);
                raf.seek(endCpOffset);
                raf.writeLong(currentOffset);
                currentOffset = raf.getFilePointer();
                Debug.log("CP OFFSET = " + currentOffset);
            }
        }

        logTruncate();
    }

    /**
     * 截断日志文件，删除不再需要的旧日志记录，以减少日志文件的大小。
     * <p>
     * TODO:
     *  1.首先确定可以安全截断的位置（minLogRecord）：
     *      读取检查点位置（cpLoc）
     *      如果存在检查点，读取所有未完成事务的第一条日志记录位置
     *      找出所有这些位置中的最小值，作为截断点
     *  2.创建一个新的临时日志文件，将截断点之后的所有日志记录复制到新文件中：
     *      调整所有日志记录中的偏移量引用
     *      根据记录类型（更新、检查点、开始事务等）正确处理不同类型的记录
     *  3.替换原始日志文件：
     *      关闭原始文件
     *      删除原始文件
     *      将新文件重命名为原始文件名
     *      重新打开文件并定位到文件末尾
     */
    public synchronized void logTruncate() throws IOException {
        // 日志记录数加一
        preAppend();
        // 获取检查点位置
        raf.seek(0);
        long cpLoc = raf.readLong();
        // 首先确定可以安全截断的位置
        long minLogRecord = cpLoc;

        // 如果存在检查点，读取所有未完成事务的第一条日志记录位置，找出所有这些位置中的最小值，作为截断点
        if (cpLoc != -1L) {
            raf.seek(cpLoc);
            /**
             * 检查点记录格式如下：
             * 检查点记录类型(CHECKPOINT_RECORD)
             * 事务id(-1)
             * 未完成事务的个数
             * [未完成事务的tid, 未完成事务对应第一条日志记录的偏移量 ...]
             *
             * @see {@link #logCheckpoint()}
             */
            int cpType = raf.readInt();
            @SuppressWarnings("unused")
            long cpTid = raf.readLong();
            if (cpType != CHECKPOINT_RECORD) {
                throw new RuntimeException("Checkpoint pointer does not point to checkpoint record");
            }
            // 读取未完成事务的个数
            int numOutstanding = raf.readInt();
            // 读取未完成事务的tid和其对应第一条日志记录的偏移量
            for (int i = 0; i < numOutstanding; i++) {
                @SuppressWarnings("unused")
                long tid = raf.readLong();
                long firstLogRecord = raf.readLong();
                if (firstLogRecord < minLogRecord) {
                    minLogRecord = firstLogRecord;
                }
            }
        }

        // 通过上述操作，我们可以截断minLogRecord之前的所有内容
        // 创建一个新的临时日志文件，将截断点之后的所有日志记录复制到新文件中
        File newFile = new File("log.tmp");
        newFile.deleteOnExit();
        RandomAccessFile newLog = new RandomAccessFile(newFile, "rw");
        newLog.seek(0);
        // 因为要将旧的检查点以后的内容写入到新文件中，则需要计算偏移量，再进行写相关内容
        newLog.writeLong((cpLoc - minLogRecord) + LONG_SIZE);
        raf.seek(minLogRecord);
        // 因为截断后偏移量不同，重写日志记录
        while (true) {
            try {
                // 读取日志类型和事务id
                int logType = raf.readInt();
                long logTid = raf.readLong();
                // 计算新日志记录的偏移量
                long newLogStart = newLog.getFilePointer();

                Debug.log("NEW START = " + newLogStart);

                // 写入日志类型和事务id
                newLog.writeInt(logType);
                newLog.writeLong(logTid);
                switch (logType) {
                    // 处理更新记录
                    case UPDATE_RECORD:
                        // 读取前镜像和后镜像
                        Page before = readPageData(raf);
                        Page after = readPageData(raf);
                        // 写入页面数据
                        writePageData(newLog, before);
                        writePageData(newLog, after);
                        break;
                    // 处理检查点记录
                    case CHECKPOINT_RECORD:
                        // 在老日志中读取未完成事务的个数
                        int numXactions = raf.readInt();
                        // 在新日志中写入未完成事务的个数
                        newLog.writeInt(numXactions);
                        while (numXactions-- > 0) {
                            // 在老日志读取未完成事务的tid和其对应第一条日志记录的偏移量
                            long tid = raf.readLong();
                            long offset = raf.readLong();
                            // 在新日志中写入未完成事务的tid和其对应第一条日志记录的偏移量
                            newLog.writeLong(tid);
                            newLog.writeLong((offset - minLogRecord) + LONG_SIZE);
                        }
                        break;
                    // 对应BEGIN_RECORD日志，在此之前已经写入了日志类型和事务id，现在需要维护事务与其第一条日志的映射关系
                    case BEGIN_RECORD:
                        tidToFirstLogRecord.put(logTid, newLogStart);
                        break;
                    // 对应ABORT_RECORD日志，在此之前已经写入了日志类型和事务id，因为这种日志只是一个标志，没有任何数据，所以在此无需进一步处理
                    case ABORT_RECORD:
                        break;
                }

                // 写入日志记录的偏移量
                newLog.writeLong(newLogStart);
                raf.readLong();
            } catch (EOFException e) {
                break;
            }
        }

        Debug.log("TRUNCATING LOG;  WAS " + raf.length() + " BYTES ; NEW START : " + minLogRecord + " NEW LENGTH: " + (raf.length() - minLogRecord));

        raf.close();
        logFile.delete();
        newFile.renameTo(logFile);
        raf = new RandomAccessFile(logFile, "rw");
        raf.seek(raf.length());
        newFile.delete();

        currentOffset = raf.getFilePointer();
//        print();
    }

    /**
     * 回滚指定的事务，将其更新的任何页面的状态设置为更新前的状态。
     * 为了保持事务语义，不应对已经提交的事务调用此方法（尽管此方法可能不会强制执行此规则）。
     *
     * @param tid 要回滚的事务
     */
    public void rollback(TransactionId tid) throws NoSuchElementException, IOException {
        synchronized (Database.getBufferPool()) {
            synchronized (this) {
                // 日志记录数加一
                preAppend();
                // 将文件指针移动到事务开始的位置
                raf.seek(tidToFirstLogRecord.get(tid.getId()));
                // 需要回滚的页
                Set<PageId> rollbackPage = new HashSet<>();
                while (true) {
                    try {
                        // 读取日志类型和事务id
                        int logType = raf.readInt();
                        long logTid = raf.readLong();
                        // 根据日志类型分别处理
                        switch (logType) {
                            // 除了update类型的日志，其他日志都需要跳过
                            // 跳过检查点类型的记录
                            case CHECKPOINT_RECORD:
                                int keySize = raf.readInt();
                                while (keySize-- > 0) {
                                    raf.readLong();
                                    raf.readLong();
                                }
                                break;
                            // 处理update类型的记录
                            case UPDATE_RECORD:
                                Page beforeImg = readPageData(raf);
                                Page afterImg = readPageData(raf);
                                // 每次回滚对应页只能回滚上一次版本，因此一个页中的多次修改记录也只能rollback一次
                                if (logTid == tid.getId() && !rollbackPage.contains(beforeImg.getId())) {
                                    rollbackPage.add(beforeImg.getId());
                                    DbFile file = Database.getCatalog().getDatabaseFile(beforeImg.getId().getTableId());
                                    file.writePage(beforeImg);
                                    Database.getBufferPool().discardPage(afterImg.getId());
                                }
                        }
                        // 跳过偏移量offset
                        raf.readLong();
                    } catch (EOFException e) {
                        break;
                    }
                }
            }
        }
        // 最后删除map中的记录
        tidToFirstLogRecord.remove(tid.getId());
    }

    /**
     * 关闭日志系统，写出任何必要的状态，以便启动可以快速进行（无需进行大量恢复）。
     */
    public synchronized void shutdown() {
        try {
            // 关闭系统的简单方法是写入一个检查点记录
            logCheckpoint();
            raf.close();
        } catch (IOException e) {
            System.out.println("ERROR SHUTTING DOWN -- IGNORING.");
            e.printStackTrace();
        }
    }

    /**
     * 通过确保已提交事务的更新被安装且未提交事务的更新不被安装来恢复数据库系统。
     * <p>
     * TODO:
     *  人话如下:
     *      1.已提交事务的更新写入了日志记录，但未写入对应数据库磁盘文件，需要进行redo操作
     *      2.未提交事务的更新写入了日志记录，且写入了对应数据库磁盘文件，需要进行undo操作
     */
    public void recover() throws IOException {
        synchronized (Database.getBufferPool()) {
            synchronized (this) {
                recoveryUndecided = false;
                raf = new RandomAccessFile(logFile, "rw");
                // 计算日志记录中的恢复点
                long recoverOffset = getRecoverOffset();
                if (recoverOffset != -1L) {
                    raf.seek(recoverOffset);
                }
                // 从日志记录中读取的信息
                // 对应事务操作过的页面的beforeImages和afterImages
                Map<Long, List<Page>> beforeImages = new HashMap<>();
                Map<Long, List<Page>> afterImages = new HashMap<>();
                // 已提交事务的集合
                HashSet<Long> committed = new HashSet<>();
                while (true) {
                    try {
                        // 读取日志类型和事务id
                        int logType = raf.readInt();
                        long logTid = raf.readLong();
                        // 根据日志类型分别处理
                        switch (logType) {
                            // 跳过开始记录
                            case BEGIN_RECORD:
                                break;
                            // 跳过中止记录，因为中止事务已经回滚
                            case ABORT_RECORD:
//                                beforeImages.remove(logTid);
//                                afterImages.remove(logTid);
                                break;
                            // 处理提交记录
                            case COMMIT_RECORD:
                                committed.add(logTid);
                                break;
                            // 处理检查点记录并跳过
                            case CHECKPOINT_RECORD:
                                int keySize = raf.readInt();
                                while (keySize-- > 0) {
                                    raf.readLong();
                                    raf.readLong();
                                }
                                break;
                            // 处理更新记录
                            case UPDATE_RECORD:
                                Page beforeImg = readPageData(raf);
                                Page afterImg = readPageData(raf);
                                // TODO:一个事务可能同时操作多个页面，也可以多次操作同一个页面，所以存储的页面列表可能是同一页面的不同时期的版本
                                List<Page> undoList = beforeImages.getOrDefault(logTid, new ArrayList<>());
                                List<Page> redoList = afterImages.getOrDefault(logTid, new ArrayList<>());
                                undoList.add(beforeImg);
                                redoList.add(afterImg);
                                beforeImages.put(logTid, undoList);
                                afterImages.put(logTid, redoList);
                        }
                        // 略过offset
                        raf.readLong();
                    } catch (EOFException e) {
                        break;
                    }

                }
                // 处理未提交的事务利用before进行undo
                for (long tid : beforeImages.keySet()) {
                    if (!committed.contains(tid)) {
                        List<Page> pages = beforeImages.get(tid);
                        // TODO:顺序处理，因为beforeImages中存储的页面列表可能是同一页面的不同时期的版本，逆序处理可以保证回滚到最早的版本
                        for (int i = pages.size() - 1; i >= 0; i--) {
                            Database.getCatalog().getDatabaseFile(pages.get(i).getId().getTableId()).writePage(pages.get(i));
                        }
                    }
                }

                // 处理已提交事务利用after进行redo
                for (long tid : committed) {
                    if (afterImages.containsKey(tid)) {
                        List<Page> pages = afterImages.get(tid);
                        // TODO:顺序处理，因为afterImages中存储的页面列表可能是同一页面的不同时期的版本，顺序处理可以保证恢复到事务提交时的状态
                        for (Page redo : pages) {
                            Database.getCatalog().getDatabaseFile(redo.getId().getTableId()).writePage(redo);
                        }
                    }
                }
            }
        }
    }

    /**
     * 获取日志记录中的恢复点。
     * <p>
     * 以日志记录的检查点为起始点，往后寻找最早且正在活跃的事务，该事务对应的offset即为恢复点(偏移量小于Checkpoint)
     * tidToFirstLogRecord中记录中只有正在活跃的事务，无法找到最早的那一个事务
     *
     * @return
     */
    public synchronized long getRecoverOffset() {
        try {
            raf.seek(0);
            long checkPoint = raf.readLong();
            if (checkPoint == -1) {
                return -1L;
            } else {
                /**
                 * 检查点记录格式如下：
                 * 检查点记录类型(CHECKPOINT_RECORD)
                 * 事务id(-1)
                 * 未完成事务的个数
                 * [未完成事务的tid, 未完成事务对应第一条日志记录的偏移量 ...]
                 *
                 * @see {@link #logCheckpoint()}
                 */
                // 移动到检查点,并略过日志头（type,tid信息）
                raf.seek(checkPoint);
                // 略过检查点记录类型
                raf.readInt();
                // 略过事务id(-1)
                raf.readLong();
                // 读取未完成事务的个数
                int keySize = raf.readInt();
                long recoverOffset = Long.MAX_VALUE;
                while (keySize-- > 0) {
                    // 读取未完成事务的tid和其对应第一条日志记录的偏移量
                    raf.readLong();
                    long offset = raf.readLong();
                    if (offset < recoverOffset) {
                        recoverOffset = offset;
                    }
                }
                return recoverOffset;
            }
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }

    /**
     * 打印出日志的人类可读表示形式
     */
    public void print() throws IOException {
        long curOffset = raf.getFilePointer();

        raf.seek(0);

        System.out.println("0: checkpoint record at offset " + raf.readLong());

        while (true) {
            try {
                int cpType = raf.readInt();
                long cpTid = raf.readLong();

                System.out.println((raf.getFilePointer() - (INT_SIZE + LONG_SIZE)) + ": RECORD TYPE " + cpType);
                System.out.println((raf.getFilePointer() - LONG_SIZE) + ": TID " + cpTid);

                switch (cpType) {
                    case BEGIN_RECORD:
                        System.out.println(" (BEGIN)");
                        System.out.println(raf.getFilePointer() + ": RECORD START OFFSET: " + raf.readLong());
                        break;
                    case ABORT_RECORD:
                        System.out.println(" (ABORT)");
                        System.out.println(raf.getFilePointer() + ": RECORD START OFFSET: " + raf.readLong());
                        break;
                    case COMMIT_RECORD:
                        System.out.println(" (COMMIT)");
                        System.out.println(raf.getFilePointer() + ": RECORD START OFFSET: " + raf.readLong());
                        break;

                    case CHECKPOINT_RECORD:
                        System.out.println(" (CHECKPOINT)");
                        int numTransactions = raf.readInt();
                        System.out.println((raf.getFilePointer() - INT_SIZE) + ": NUMBER OF OUTSTANDING RECORDS: " + numTransactions);

                        while (numTransactions-- > 0) {
                            long tid = raf.readLong();
                            long firstRecord = raf.readLong();
                            System.out.println((raf.getFilePointer() - (LONG_SIZE + LONG_SIZE)) + ": TID: " + tid);
                            System.out.println((raf.getFilePointer() - LONG_SIZE) + ": FIRST LOG RECORD: " + firstRecord);
                        }
                        System.out.println(raf.getFilePointer() + ": RECORD START OFFSET: " + raf.readLong());

                        break;
                    case UPDATE_RECORD:
                        System.out.println(" (UPDATE)");

                        long start = raf.getFilePointer();
                        Page before = readPageData(raf);

                        long middle = raf.getFilePointer();
                        Page after = readPageData(raf);

                        System.out.println(start + ": before image table id " + before.getId().getTableId());
                        System.out.println((start + INT_SIZE) + ": before image page number " + before.getId().getPageNumber());
                        System.out.println((start + INT_SIZE) + " TO " + (middle - INT_SIZE) + ": page data");

                        System.out.println(middle + ": after image table id " + after.getId().getTableId());
                        System.out.println((middle + INT_SIZE) + ": after image page number " + after.getId().getPageNumber());
                        System.out.println((middle + INT_SIZE) + " TO " + (raf.getFilePointer()) + ": page data");

                        System.out.println(raf.getFilePointer() + ": RECORD START OFFSET: " + raf.readLong());

                        break;
                }

            } catch (EOFException e) {
                //e.printStackTrace();
                break;
            }
        }

        // Return the file pointer to its original position
        raf.seek(curOffset);
    }

    public synchronized void force() throws IOException {
        // TODO:force(true)强制将此通道文件的任何更新写入包含该文件的存储设备
        raf.getChannel().force(true);
    }

}
