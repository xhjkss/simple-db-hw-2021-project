package simpledb.transaction.lock;

import simpledb.common.Permissions;
import simpledb.storage.PageId;
import simpledb.transaction.TransactionAbortedException;
import simpledb.transaction.TransactionId;

import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.locks.*;

/**
 * LockManager
 *
 * @author XJks
 * @description 锁管理器，支持页面级 S/X 锁，支持锁升级、等待图死锁检测。acquire 可重入（重复获取同一锁不会报错也不计数），release 一次即完全释放该事务在该资源上的锁。
 */
public class LockManager {

    /**
     * 声明枚举，表示两种锁类型。
     * 锁类型：共享（S）与独占（X）
     */
    public enum LockType {SHARED, EXCLUSIVE}

    /**
     * 单个资源的锁状态对象，描述一个资源当前的锁状态
     */
    private static final class LockState {
        /**
         * 当前资源的锁模式：null/S/X
         */
        LockType mode = null;

        /**
         * 当前持有该资源锁的事务集合（不计次数）
         */
        final Set<TransactionId> owners = new HashSet<>();

        /**
         * 判断该资源是否被持锁
         *
         * @return 若有人持有锁则为 true，否则为 false
         */
        boolean isHeld() {
            // 只要集合非空，即有人持有锁
            return !owners.isEmpty();
        }

        /**
         * 持有该资源锁的事务数量
         *
         * @return 持有该资源锁的事务数量
         */
        int holderCount() {
            return owners.size();
        }

        /**
         * 判断某事务是否“以共享方式”持有
         *
         * @param tid 事务 ID
         * @return 若该事务以共享方式持有则为 true，否则为 false
         */
        boolean holdsShared(TransactionId tid) {
            // 如果模式为 S 且包含该事务，则为 true
            return mode == LockType.SHARED && owners.contains(tid);
        }

        /**
         * 判断某事务是否“以独占方式”持有
         *
         * @param tid 事务 ID
         * @return 若该事务以独占方式持有则为 true，否则为 false
         */
        boolean holdsExclusive(TransactionId tid) {
            // 如果模式为 X 且包含该事务，则为 true
            return mode == LockType.EXCLUSIVE && owners.contains(tid);
        }

        /**
         * 判断某事务是否是“唯一共享者”
         *
         * @param tid 事务 ID
         * @return 若该事务是唯一共享者则为 true，否则为 false
         */
        boolean isOnlySharer(TransactionId tid) {
            // 如果模式为 S，且只有一个持有者，且该持有者就是 tid，则为 true
            return mode == LockType.SHARED && owners.size() == 1 && owners.contains(tid);
        }

        /**
         * 授予共享锁给某事务，不进行重入计数
         *
         * @param tid 事务 ID
         */
        void grantShared(TransactionId tid) {
            // 若 tid 已独占持有该资源，保持独占即可（不支持锁降级，不做任何改变）
            if (holdsExclusive(tid)) {
                return;
            }
            // 若目前无人持有，设置为共享模式
            if (mode == null) {
                mode = LockType.SHARED;
            }
            // 仅共享模式下才新增共享持有者，将事务加入持有者集合
            if (mode == LockType.SHARED) {
                owners.add(tid);
            }
            // 若此刻为 X 且不是该事务独占，不应走到这里，外层兼容性检查已拦下
        }

        /**
         * 授予独占锁给某事务，不进行重入计数，TODO:不进行兼容性检查，因为外层已保证安全
         *
         * @param tid 事务 ID
         */
        void grantExclusive(TransactionId tid) {
            // 设置为独占模式
            mode = LockType.EXCLUSIVE;
            // 清空原有持有者
            owners.clear();
            // 仅该事务独占持有
            owners.add(tid);
        }

        /**
         * 锁升级。
         * 将某事务对该资源的锁从“唯一共享者”升级为独占锁，TODO:不进行兼容性检查，因为外层已保证安全。
         *
         * @param tid
         */
        void upgradeToExclusive(TransactionId tid) {
            // 切换为独占模式
            mode = LockType.EXCLUSIVE;
            // 清空共享者集合
            owners.clear();
            // 设置为独占持有
            owners.add(tid);
        }

        /**
         * 释放某事务对该资源的锁（一次彻底释放）
         *
         * @param tid 事务 ID
         * @return 若成功释放则为 true，否则为 false
         */
        boolean release(TransactionId tid) {
            // 若该事务本不持有该锁，返回 false
            if (!owners.contains(tid)) return false;
            // 从持有者集合移除该事务
            owners.remove(tid);
            // 若集合已空
            if (owners.isEmpty()) {
                // 资源回到未加锁状态
                mode = null;
            } else if (mode == LockType.EXCLUSIVE) {
                // 若进入该分支（正常流程不会出现这个分支），降级为 S 以自洽，因为 X 模式下不应出现多个 owners
                mode = LockType.SHARED;
            }
            // 返回成功释放
            return true;
        }
    }

    /**
     * 资源标识（默认用 PageId；可扩展为 RecordId 以支持行级锁）。
     * 用一个轻量包装统一各种资源主键。
     */
    public static final class ResourceId {
        /**
         * 真正的资源主键对象（PageId/RecordId…）
         */
        private final Object id;

        /**
         * 构造器
         *
         * @param id 资源主键对象（非空）
         */
        public ResourceId(Object id) {
            // 空指针保护
            this.id = Objects.requireNonNull(id);
        }

        @Override
        public boolean equals(Object o) {
            return (o instanceof ResourceId) && ((ResourceId) o).id.equals(this.id);
        }

        @Override
        public int hashCode() {
            return id.hashCode();
        }

        @Override
        public String toString() {
            return "Res(" + id + ")";
        }
    }

    /**
     * 配置项：死锁检测频率，等待期间每隔多少毫秒做一次死锁检测/重试
     */
    private final long deadlockDetectIntervalMs;

    /**
     * 可选配置项：等待超时上限（null 表示不设硬超时）
     */
    private final Long waitTimeoutMs;

    /**
     * 核心表：资源锁表，资源 -> 锁状态。
     * 外层仍有全局锁保护。
     */
    private final Map<ResourceId, LockState> lockTable = new ConcurrentHashMap<>();

    /**
     * 核心表：事务到资源的反向索引，事务 -> 它目前持有的资源集合
     * 外层仍有全局锁保护。
     */
    private final Map<TransactionId, Set<ResourceId>> tx2Res = new ConcurrentHashMap<>();

    /**
     * 核心表：等待图，A -> B 表示 A 等 B，用于死锁检测（找环）。
     * 外层仍有全局锁保护。
     */
    private final Map<TransactionId, Set<TransactionId>> waitsFor = new ConcurrentHashMap<>();

    /**
     * 全局互斥锁，保护上面所有共享结构（协调等待与唤醒）
     */
    private final ReentrantLock mu = new ReentrantLock();

    /**
     * 条件变量，用于等待/唤醒获取锁的线程（协调等待与唤醒）
     */
    private final Condition cond = mu.newCondition();

    /**
     * 构造器：可配置死锁检测间隔和等待超时
     *
     * @param detectIntervalMs 死锁检测间隔
     * @param waitTimeoutMs    等待超时（可空）
     */
    public LockManager(long detectIntervalMs, Long waitTimeoutMs) {
        this.deadlockDetectIntervalMs = detectIntervalMs;
        this.waitTimeoutMs = waitTimeoutMs;
    }

    /**
     * 便捷构造器，使用合理默认参数（例如 500ms 检测间隔、不设硬超时）
     */
    public LockManager() {
        // 默认每 500ms 检测一次死锁；无硬超时
        this(500L, null);
    }

    /**
     * 对外 API：按权限获取“页面”的锁（S 对应 READ_ONLY，X 对应 READ_WRITE）
     *
     * @param tid  事务 ID
     * @param pid  页面 ID
     * @param perm 权限
     * @throws TransactionAbortedException 若获取过程中检测到死锁或超时则抛出该异常
     */
    public void acquire(TransactionId tid, PageId pid, Permissions perm) throws TransactionAbortedException {
        // 获取页面锁，可能阻塞或抛出中止，在此之前将 PageId 包一层 ResourceId 再走通用流程
        acquire(tid, new ResourceId(pid), toLockType(perm));
    }

    /**
     * 通用 API：获取某资源（ResourceId）的 S/X 锁
     *
     * @param tid 事务 ID
     * @param rid 页面 ID
     * @param req 请求的锁类型
     * @throws TransactionAbortedException 若获取过程中检测到死锁或超时则抛出该异常
     */
    public void acquire(TransactionId tid, ResourceId rid, LockType req) throws TransactionAbortedException {
        // 加全局互斥，保护共享状态
        mu.lock();
        try {
            // 记录开始等待时间用于超时控制
            long start = System.currentTimeMillis();
            // 找到该资源的锁状态，没有则创建 LockState 用于管理该资源
            LockState st = lockTable.computeIfAbsent(rid, k -> new LockState());

            // 快速路径：此刻就能拿到
            if (canGrantNow(st, tid, req)) {
                // 直接授予并登记
                grant(st, tid, rid, req);
                // 返回成功
                return;
            }

            // 进入等待-检测-重试循环
            while (true) {
                // 计算当前阻塞我的事务集合，取决于资源当前模式与持有者
                Set<TransactionId> blockers = currentBlockers(st, tid, req);
                // 在等待图中登记“我 -> 阻塞我的人”
                setWaitEdges(tid, blockers);

                // 做一次死锁检测（DFS 找环）
                if (detectCycleFrom(tid)) {
                    // 清理我的等待边
                    clearWaitEdges(tid);
                    // 若成环，直接中止我（牺牲者策略）
                    throw new TransactionAbortedException();
                }

                // 检查等待超时（若配置了超时上限）
                if (waitTimeoutMs != null && System.currentTimeMillis() - start > waitTimeoutMs) {
                    // 清理等待边
                    clearWaitEdges(tid);
                    // 超时中止事务
                    throw new TransactionAbortedException();
                }

                try {
                    // 使用条件变量等待，挂起等待一小段时间，等待 deadlockDetectIntervalMs 毫秒后再次重试
                    cond.await(deadlockDetectIntervalMs, TimeUnit.MILLISECONDS);
                } catch (InterruptedException ie) {
                    // 若线程被中断，恢复中断标记
                    Thread.currentThread().interrupt();
                    // 清理等待边
                    clearWaitEdges(tid);
                    // 视为中止
                    throw new TransactionAbortedException();
                }

                // 醒来后重新获取资源锁状态引用，（理论上仍在表中，这里只是稳妥）
                st = lockTable.computeIfAbsent(rid, k -> new LockState());

                // 再次检查是否可以授予
                if (canGrantNow(st, tid, req)) {
                    // 授予前清理等待边
                    clearWaitEdges(tid);
                    // 真正授予锁
                    grant(st, tid, rid, req);
                    // 返回成功
                    return;
                }
                // 否则继续 while 循环：再等一会再试
            }
        } finally {
            // 无论成功/异常都要执行，释放全局互斥
            mu.unlock();
        }
    }

    /**
     * 对外 API：释放“页面”的锁（一次即彻底释放该事务对该资源的持锁）
     *
     * @param tid 事务 ID
     * @param pid 页面 ID
     */
    public void release(TransactionId tid, PageId pid) {
        // 包装成 ResourceId 走通用版本
        release(tid, new ResourceId(pid));
    }

    /**
     * 通用 API：彻底释放该事务在某资源上的锁，一次性释放，不处理重入计数
     *
     * @param tid 事务 ID
     * @param rid 资源 ID
     */
    public void release(TransactionId tid, ResourceId rid) {
        // 加全局互斥，保护共享状态
        mu.lock();
        try {
            // 查找资源的锁状态
            LockState st = lockTable.get(rid);
            // 若状态不存在，说明已无锁，直接返回
            if (st == null) return;
            // 从 owners 中移除该事务，并维护模式
            boolean changed = st.release(tid);
            // 若确实发生了释放
            if (changed) {
                // 找到该事务登记的资源集合
                Set<ResourceId> set = tx2Res.get(tid);
                // 处理该集合
                if (set != null) {
                    // 从集合中删去该资源
                    set.remove(rid);
                    // 若事务不再持有任何资源，清理该事务项
                    if (set.isEmpty()) {
                        tx2Res.remove(tid);
                    }
                }
                // 唤醒所有等待线程尝试继续获取
                cond.signalAll();
            }
            // 若资源已无人持有，从锁表移除该资源项，节省空间
            if (st.mode == null) {
                lockTable.remove(rid);
            }
            // TODO:防御性编程，应对异常情况，从等待图移除该事务节点
            removeWaitVertex(tid);
        } finally {
            // 释放全局互斥锁
            mu.unlock();
        }
    }

    /**
     * 释放一个事务持有的“全部资源”的锁（用于提交/回滚）
     *
     * @param tid 事务 ID
     */
    public void releaseAll(TransactionId tid) {
        // 加全局互斥
        mu.lock();
        try {
            // 取出该事务当前登记的资源集合
            Set<ResourceId> set = tx2Res.remove(tid);
            // 若为空，说明无锁可释放
            if (set == null || set.isEmpty()) {
                // 防御性编程，应对异常情况，清理等待图节点
                removeWaitVertex(tid);
                // 返回
                return;
            }
            // 复制一份，避免遍历中修改原集合
            List<ResourceId> copy = new ArrayList<>(set);
            // 遍历每个资源
            for (ResourceId rid : copy) {
                // 查出锁状态
                LockState st = lockTable.get(rid);
                // 处理该状态
                if (st != null) {
                    // 从 owners 中移除该事务
                    st.release(tid);
                    // 若无人持有，从锁表移除该资源项
                    if (st.mode == null) {
                        lockTable.remove(rid);
                    }
                }
            }
            // 清理等待图节点
            removeWaitVertex(tid);
            // 唤醒所有等待线程（可能有机会获取了）
            cond.signalAll();
        } finally {
            // 释放全局互斥
            mu.unlock();
        }
    }

    /**
     * 查询：某事务当前是否对某页面持有锁（S 或 X 任一均算持有）
     *
     * @param tid 事务 ID
     * @param pid 页面 ID
     * @return 若持有则为 true，否则为 false
     */
    public boolean holdsLock(TransactionId tid, PageId pid) {
        // 查找该页面的锁状态
        LockState st = lockTable.get(new ResourceId(pid));
        // 若存在且 owners 含该事务则为真
        return st != null && st.owners.contains(tid);
    }

    // ======================= 内部工具方法 =======================

    /**
     * 将 SimpleDB 的权限映射为锁类型
     *
     * @param perm 权限
     * @return 对应的锁类型
     */
    private LockType toLockType(Permissions perm) {
        // 只读 -> 共享锁，读写 -> 独占锁
        return (perm == Permissions.READ_ONLY) ? LockType.SHARED : LockType.EXCLUSIVE;
    }

    /**
     * 判断“此刻能否直接授予锁”
     *
     * @param st  锁状态
     * @param tid 发起请求的事务
     * @param req 请求的锁型（S/X）
     * @return 若能立即授予则为 true，否则为 false
     */
    private boolean canGrantNow(LockState st, TransactionId tid, LockType req) {
        // 若资源当前无人持有，返回 true 表示可授予
        if (!st.isHeld()) {
            return true;
        }
        // 若该事务已是独占持有者，返回 true 表示可授予（重入），但是保持 X
        if (st.holdsExclusive(tid)) {
            return true;
        }
        // 如果请求 S 且当前为 S，则是可授予的（多个 S 可并存）
        if (req == LockType.SHARED && st.mode == LockType.SHARED) {
            return true;
        }
        // 若请求 X 且 tid 是唯一共享者，可直接升级为 X，返回 true 表示可授予
        if (req == LockType.EXCLUSIVE && st.isOnlySharer(tid)) {
            return true;
        }
        // 其它情况均需等待
        return false;
    }

    /**
     * 计算“此刻阻塞我”的事务集合
     *
     * @param st  锁状态
     * @param tid 发起请求的事务
     * @param req 请求的锁型（S/X）
     * @return 阻塞我的事务集合
     */
    private Set<TransactionId> currentBlockers(LockState st, TransactionId tid, LockType req) {
        // 结果集合
        Set<TransactionId> bs = new HashSet<>();
        // 无人持有则无人阻塞
        if (!st.isHeld()) return bs;
        // 请求共享锁时
        if (req == LockType.SHARED) {
            // 若当前状态是独占，且独占者不是我
            if (st.mode == LockType.EXCLUSIVE && !st.holdsExclusive(tid)) {
                // 那么独占者就是我的阻塞者，（正常情况只有一个独占者）
                bs.addAll(st.owners);
            }
        } else {
            // 请求独占锁时
            for (TransactionId o : st.owners) {
                // 任何现有持有者（S 或 X），只要不是我自己，都会阻塞我
                if (!o.equals(tid)) {
                    bs.add(o);
                }
            }
        }
        // 返回阻塞集合
        return bs;
    }

    /**
     * 授予锁并登记
     *
     * @param st  锁状态
     * @param tid 事务
     * @param rid 资源
     * @param req 请求的锁型
     */
    private void grant(LockState st, TransactionId tid, ResourceId rid, LockType req) {
        // 若请求 S，走共享授予（若已 X 且是我，则保持 X）
        if (req == LockType.SHARED) {
            st.grantShared(tid);
        } else {
            // 若请求 X
            if (st.isOnlySharer(tid)) {
                // 如果我是唯一共享者，则升级为独占
                st.upgradeToExclusive(tid);
            } else {
                // 否则直接授予独占（前置判断已确保安全）
                st.grantExclusive(tid);
            }
        }
        // 在“事务 -> 资源集合”登记
        tx2Res.computeIfAbsent(tid, k -> ConcurrentHashMap.newKeySet()).add(rid);
        // 授予后唤醒等待者以便后续竞争
        cond.signalAll();
    }

    // ======================= 等待图维护与死锁检测 =======================

    /**
     * 在等待图中设置边：waiter -> blockers
     *
     * @param waiter   等待者
     * @param blockers 阻塞者集合
     */
    private void setWaitEdges(TransactionId waiter, Set<TransactionId> blockers) {
        // 若没有阻塞者，则移除该等待节点的出边
        if (blockers == null || blockers.isEmpty()) {
            waitsFor.remove(waiter);
            return;
        }
        // 用阻塞者集合替换/设置该节点出边
        waitsFor.put(waiter, new HashSet<>(blockers));
    }

    /**
     * 清理等待图中某事务的等待边
     *
     * @param waiter 等待者
     */
    private void clearWaitEdges(TransactionId waiter) {
        // 直接移除该键
        waitsFor.remove(waiter);
    }

    /**
     * 从等待图中移除一个顶点（出入边都清理）
     *
     * @param tid 事务 ID
     */
    private void removeWaitVertex(TransactionId tid) {
        // 删出边
        waitsFor.remove(tid);
        // 遍历所有其它节点的出边集合，删入边
        for (Set<TransactionId> outs : waitsFor.values()) {
            outs.remove(tid);
        }
    }

    /**
     * 从某节点出发检测等待图中的环（死锁）
     *
     * @param start 起点事务 ID
     * @return 若发现环则为 true，否则为 false
     */
    private boolean detectCycleFrom(TransactionId start) {
        // 记录访问过的节点
        Set<TransactionId> vis = new HashSet<>();
        // 当前递归栈上的节点（用于判回边）
        Set<TransactionId> stack = new HashSet<>();
        // 调 DFS
        return dfs(start, vis, stack);
    }

    /**
     * 深度优先搜索检测环
     *
     * @param v     当前节点
     * @param vis   已访问集合
     * @param stack 递归栈集合
     * @return 若发现环则为 true，否则为 false
     */
    private boolean dfs(TransactionId v, Set<TransactionId> vis, Set<TransactionId> stack) {
        // 若该点已访问过，直接返回不成环（由其它路径检查），TODO:如果在 detectCycleFrom 方法中为所有点都调用 dfs，则该分支就是剪枝作用。
        if (!vis.add(v)) {
            return false;
        }
        // 入栈（标记当前在递归路径上）
        stack.add(v);
        // 遍历 v 的所有出边， 若无出边则遍历空集
        for (TransactionId w : waitsFor.getOrDefault(v, Collections.emptySet())) {
            // 处理未访问的后继
            if (!vis.contains(w)) {
                // 递归深入，若子路径发现环，向上返回 true
                if (dfs(w, vis, stack)) {
                    return true;
                }
            } else if (stack.contains(w)) {
                // 若后继已在当前栈上，发现回边 => 存在环，返回 true
                return true;
            }
        }
        // 退出当前点，出栈
        stack.remove(v);
        // 没发现环
        return false;
    }

    // ======================= 扩展提示（可选实现行级/多粒度）=======================
    // 1) 行级锁：将 ResourceId 包装为 new ResourceId(new RecordId(pid, slotNo)) 即可。
    // 2) 多粒度锁：扩展 LockType 为 IS/IX/S/SIX/X，并在 canGrantNow/currentBlockers 定义兼容矩阵。
    // 3) 公平性：可为每个资源维护等待队列（FIFO），按顺序唤醒，减少饥饿。
}
