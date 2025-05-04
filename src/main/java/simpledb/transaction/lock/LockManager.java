package simpledb.transaction.lock;

import simpledb.common.Permissions;
import simpledb.storage.PageId;
import simpledb.transaction.TransactionId;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * LockManager
 *
 * @author XJks
 * @description 锁管理器，只支持锁粒度为页面级别
 *              todo:等研究明白就实现更细粒度的锁
 *              todo:当前锁管理器的实现依赖了线程主动休眠，但是会空转cpu，等研究明白就使用juc来实现线程真正阻塞和唤醒
 */

public class LockManager {
    /**
     * 辅助类，存储事务获取的页面锁信息(某个事务已经获取到了页面锁)
     */
    private class PageLock {
        private TransactionId transactionId;
        private Permissions permissions;

        private PageLock(TransactionId transactionId, Permissions permissions) {
            this.transactionId = transactionId;
            this.permissions = permissions;
        }

        public boolean equals(Object o) {
            if (o == null) {
                return false;
            }

            if (this == o) {
                return true;
            }

            if (o instanceof PageLock) {
                PageLock another = (PageLock) o;
                return this.transactionId.equals(another.transactionId) && this.permissions == another.permissions;
            }

            return false;
        }
    }

    /**
     * 辅助类，存储事务所持有或所等待的页面锁信息(某个事务未获取页面锁)，用于死锁检测
     */
    private class PageLockInfo {
        private PageId pageId;
        private Permissions permissions;

        private PageLockInfo(PageId pageId, Permissions permissions) {
            this.pageId = pageId;
            this.permissions = permissions;
        }

        public boolean equals(Object o) {
            if (o == null) {
                return false;
            }

            if (this == o) {
                return true;
            }

            if (o instanceof PageLockInfo) {
                PageLockInfo another = (PageLockInfo) o;
                return this.pageId.equals(another.pageId) && this.permissions == another.permissions;
            }

            return false;
        }
    }

    /**
     * 存储事务获取的页面锁信息
     */
    private Map<PageId, List<PageLock>> pageLockMap;

    /**
     * 存储事务所持有页面锁信息
     */
    private Map<TransactionId, List<PageLockInfo>> holdPageLockMap;

    /**
     * 存储事务所等待的页面锁信息
     */
    private Map<TransactionId, List<PageLockInfo>> waitPageLockMap;

    public LockManager() {
        pageLockMap = new ConcurrentHashMap<>();
        holdPageLockMap = new ConcurrentHashMap<>();
        waitPageLockMap = new ConcurrentHashMap<>();
    }

    /**
     * 尝试获取页面锁
     * <p>
     * TODO:操作逻辑如下:
     *      1.tid获取pid读锁：
     *          1.1 如果pid没有被锁，tid直接获取读锁
     *          1.2 如果pid被锁，判断锁的类型，如果全为读锁，tid直接获取读锁。如果存在写锁，tid等待获取读锁，将等待信息加入waitPageLockMap中
     *          补充:如果pid被某个事务获取了写锁，则pageLockMap对应列表中的锁数量最多为2，即读锁和写锁。当前事务需要进行特判处理
     *              如果pid被多个事务获取了读锁，如果pageLockMap对应列表中的锁数量大于等于3，则说明pid被多个事务获取了读锁，当前事务可以直接获取读锁
     *      2.tid获取pid写锁：
     *          2.1 如果pid没有被锁，tid直接获取写锁
     *          2.2 如果pid被锁，tid等待获取写锁，将等待信息加入waitPageLockMap中
     *
     * @param tid         事务id
     * @param pid         页面id
     * @param permissions 锁的类型，读锁/写锁
     * @return
     */
    public boolean tryAcquirePageLock(TransactionId tid, PageId pid, Permissions permissions) {
        // 双检锁模式初始化对应页面的锁信息列表
        if (!pageLockMap.containsKey(pid)) {
            synchronized (pageLockMap) {
                if (!pageLockMap.containsKey(pid)) {
                    pageLockMap.put(pid, new ArrayList<>());
                }
            }
        }

        // 判断holdPageLockMap中是否已经存在锁信息，如果存在则不需要重复添加
        List<PageLockInfo> pageLockInfos = holdPageLockMap.get(tid);
        PageLockInfo pageLockInfo = new PageLockInfo(pid, permissions);
        if (pageLockInfos != null && !pageLockInfos.isEmpty()) {
            for (PageLockInfo pageLockInfoTemp : pageLockInfos) {
                if (pageLockInfo.equals(pageLockInfoTemp)) {
                    return true;
                }
            }
        }


        // 以下是实际获取锁的操作
        // 获取锁的结果
        boolean result;

        // 获取读锁
        if (permissions == Permissions.READ_ONLY) {
            List<PageLock> pageLocks = pageLockMap.get(pid);
            synchronized (pageLocks) {
                if (pageLocks.isEmpty()) {
                    // 如果页面没有被锁，则直接获取读锁
                    doAcquirePageLock(tid, pid, permissions);
                    result = true;
                } else {
                    // 如果pid被锁，判断锁的类型，如果全为读锁，tid直接获取读锁。如果存在写锁，tid等待获取读锁，将等待信息加入waitPageLockMap中
                    if (pageLocks.size() == 1) {
                        // map中的锁是读锁，直接获取
                        if (pageLocks.get(0).permissions == Permissions.READ_ONLY) {
                            doAcquirePageLock(tid, pid, permissions);
                            result = true;
                        } else if (pageLocks.get(0).transactionId == tid) {
                            doAcquirePageLock(tid, pid, permissions);
                            result = true;
                        } else {
                            // map中的锁是写锁，tid等待获取读锁，将等待信息加入waitPageLockMap中
                            waitPageLock(tid, pid, permissions);
                            result = false;
                        }
                    } else if (pageLocks.size() == 2) {
                        // 如果pid被某个事务获取了写锁，则pageLockMap对应列表中的锁数量最多为2，即读锁和写锁。当前事务需要进行特判处理
                        if (pageLocks.get(0).permissions == Permissions.READ_ONLY && pageLocks.get(1).permissions == Permissions.READ_ONLY) {
                            // 如果pid被多个事务获取了读锁，如果pageLockMap对应列表中的锁数量大于等于3，则说明pid被多个事务获取了读锁，当前事务可以直接获取读锁
                            doAcquirePageLock(tid, pid, permissions);
                            result = true;
                        } else {
                            // map中的锁是写锁，tid等待获取读锁，将等待信息加入waitPageLockMap中
                            waitPageLock(tid, pid, permissions);
                            result = false;
                        }
                    } else {
                        // 如果pid被多个事务获取了读锁，如果pageLockMap对应列表中的锁数量大于等于3，则说明pid被多个事务获取了读锁，当前事务可以直接获取读锁。其他情况需要特判处理
                        doAcquirePageLock(tid, pid, permissions);
                        result = true;
                    }
                }
            }
        } else {
            // 获取写锁
            List<PageLock> pageLocks = pageLockMap.get(pid);
            synchronized (pageLocks) {
                if (pageLocks.isEmpty()) {
                    // 如果页面没有被锁，则直接获取写锁
                    doAcquirePageLock(tid, pid, permissions);
                    result = true;
                } else {
                    if (pageLocks.size() == 1 && pageLocks.get(0).transactionId.equals(tid)) {
                        // 如果当前事务已经获取了读锁，则可以直接获取写锁
                        doAcquirePageLock(tid, pid, permissions);
                        result = true;
                    } else {
                        // 如果pid被锁，tid等待获取写锁，将等待信息加入waitPageLockMap中
                        waitPageLock(tid, pid, permissions);
                        result = false;
                    }
                }
            }
        }

        // 如果获取锁成功，删除事务对应的等待锁信息
        if (result) {
            clearWaitPageLock(tid, pid, permissions);
        }
        return result;
    }

    /**
     * 当前事务获取页面锁，将锁信息信息加入Map中
     *
     * @param tid
     * @param pid
     * @param permissions
     */
    private void doAcquirePageLock(TransactionId tid, PageId pid, Permissions permissions) {
        // 将锁信息信息加入pageLockMap中
        List<PageLock> pageLocks = pageLockMap.get(pid);
        PageLock pageLock = new PageLock(tid, permissions);
        pageLocks.add(pageLock);


        // TODO:初始化对应事务所等待的锁信息列表，因为事务id是递增的，之后holdPageLockMap可能会放入许多事务id，所以在必要时才创建。且每个事务对应一个线程，则不需要进行双检锁模式创建。且使用后记得删除对应信息，方便GC
        // TODO:目前事务获取页面锁的实现是通过不断自旋来进行获取，所以只有事务第一次获取对应锁时才会将等待信息加入holdPageLockMap中
        if (!holdPageLockMap.containsKey(tid)) {
            holdPageLockMap.put(tid, new ArrayList<>());
        }
        // 判断是否已经存在等待信息，如果存在则不需要重复添加
        List<PageLockInfo> pageLockInfos = holdPageLockMap.get(tid);
        PageLockInfo pageLockInfo = new PageLockInfo(pid, permissions);
        pageLockInfos.add(pageLockInfo);
    }

    /**
     * 当前事务等待获取页面锁，将等待信息加入waitPageLockMap中
     *
     * @param tid
     * @param pid
     * @param permissions
     */
    private void waitPageLock(TransactionId tid, PageId pid, Permissions permissions) {
        // TODO:初始化对应事务所等待的锁信息列表，因为事务id是递增的，之后waitPageLockMap可能会放入许多事务id，所以在必要时才创建。且每个事务对应一个线程，则不需要进行双检锁模式创建。且使用后记得删除对应信息，方便GC
        // TODO:目前事务获取页面锁的实现是通过不断自旋来进行获取，所以只有事务第一次获取对应锁时才会将等待信息加入waitPageLockMap中
        if (!waitPageLockMap.containsKey(tid)) {
            waitPageLockMap.put(tid, new ArrayList<>());
        }
        // 判断是否已经存在等待信息，如果存在则不需要重复添加
        List<PageLockInfo> pageLockInfos = waitPageLockMap.get(tid);
        PageLockInfo pageLockInfo = new PageLockInfo(pid, permissions);
        for (PageLockInfo pageLockInfoTemp : pageLockInfos) {
            if (pageLockInfoTemp.equals(pageLockInfo)) {
                return;
            }
        }
        pageLockInfos.add(new PageLockInfo(pid, permissions));
    }

    /**
     * 删除事务对应的等待锁信息
     *
     * @param tid
     * @param pid
     * @param permissions
     */
    private void clearWaitPageLock(TransactionId tid, PageId pid, Permissions permissions) {
        if (!waitPageLockMap.containsKey(tid)) {
            return;
        }
        List<PageLockInfo> pageLockInfos = waitPageLockMap.get(tid);
        if (!pageLockInfos.isEmpty()) {
            // 删除对应锁信息
            PageLockInfo pageLockInfo = new PageLockInfo(pid, permissions);
            pageLockInfos.remove(pageLockInfo);
        }
    }

    /**
     * 删除事务对应的所有锁信息
     *
     * @param tid 事务id
     */
    public void clearAllPageLock(TransactionId tid) {
        if (waitPageLockMap.containsKey(tid)) {
            waitPageLockMap.remove(tid);
        }
        if (holdPageLockMap.containsKey(tid)) {
            // 删除事务对应的锁信息
            holdPageLockMap.get(tid).forEach(pageLockInfo -> {
                List<PageLock> pageLocks = pageLockMap.get(pageLockInfo.pageId);
                synchronized (pageLocks) {
                    pageLocks.removeIf(pageLock -> pageLock.transactionId.equals(tid));
                }
            });
            holdPageLockMap.remove(tid);
        }
    }

    /**
     * 释放页面锁
     *
     * @param tid 事务id
     * @param pid 页面id
     */
    public void releasePageLock(TransactionId tid, PageId pid) {
        if (!pageLockMap.containsKey(pid)) {
            return;
        }

        if (holdPageLockMap.containsKey(tid)) {
            // 删除事务对应的锁信息
            List<PageLock> pageLocks = pageLockMap.get(pid);
            if (pageLocks.isEmpty()) {
                return;
            }
            synchronized (pageLocks) {
                pageLocks.removeIf(pageLock -> pageLock.transactionId.equals(tid));
            }
            // 删除事务对应的锁信息
            holdPageLockMap.get(tid).removeIf(pageLockInfo -> pageLockInfo.pageId.equals(pid));
        }
    }

    /**
     * 释放页面锁
     *
     * @param tid         事务id
     * @param pid         页面id
     * @param permissions 锁的类型，读锁/写锁
     */
    public void releasePageLock(TransactionId tid, PageId pid, Permissions permissions) {
        if (!pageLockMap.containsKey(pid)) {
            return;
        }

        if (holdPageLockMap.containsKey(tid)) {
            List<PageLock> pageLocks = pageLockMap.get(pid);
            if (pageLocks.isEmpty()) {
                return;
            }
            synchronized (pageLocks) {
                PageLock pageLock = new PageLock(tid, permissions);
                pageLocks.remove(pageLock);
            }
            // 删除事务对应的锁信息
            PageLockInfo pageLockInfoTemp = new PageLockInfo(pid, permissions);
            holdPageLockMap.get(tid).removeIf(pageLockInfo -> pageLockInfo.equals(pageLockInfoTemp));
        }
    }

    /**
     * 释放页面锁
     *
     * @param tid 事务id
     * @param pid 页面id
     */
    public boolean holdPageLock(TransactionId tid, PageId pid) {
        if (holdPageLockMap.containsKey(tid)) {
            List<PageLockInfo> pageLockInfos = holdPageLockMap.get(tid);
            if (pageLockInfos.isEmpty()) {
                return false;
            }
            // TODO:防止引发并发异常，当前线程在遍历期间，当另一个线程加锁写入时，元素个数会变，可能会导致当前线程读时发生偏移，发生并发异常
            synchronized (pageLockInfos) {
                for (PageLockInfo pageLockInfo : pageLockInfos) {
                    if (pageLockInfo.pageId.equals(pid)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /**
     * 页面上是否有锁
     *
     * @param pid 页面id
     */
    public boolean pageLocked(PageId pid) {
        List<PageLock> pageLocks = pageLockMap.get(pid);
        return !pageLocks.isEmpty();
    }

    /**
     * 检测死锁
     *
     * @param tid 事务id
     * @return 如果存在死锁返回true，否则返回false
     */
    public boolean detectDeadlock(TransactionId tid) {
        Set<TransactionId> visited = new HashSet<>();
        return searchCycleByDFS(tid, visited);
    }

    /**
     * 辅助方法：递归检测是否形成了等待环
     *
     * @param current 当前正在检查的事务id
     * @param visited 已经访问过的事务集合
     * @return 是否存在环
     */
    private boolean searchCycleByDFS(TransactionId current, Set<TransactionId> visited) {
        // 已经访问过了，说明形成了环
        if (visited.contains(current)) {
            return true;
        }
        // 访问当前结点
        visited.add(current);
        // 当前事务正在等待哪些页面
        List<PageLockInfo> waitingLocks = waitPageLockMap.get(current);
        // 没有等待任何锁，不可能形成环
        if (waitingLocks == null || waitingLocks.isEmpty()) {
            return false;
        }
        for (PageLockInfo waitInfo : waitingLocks) {
            PageId waitingPageId = waitInfo.pageId;
            List<PageLock> holders = pageLockMap.get(waitingPageId);
            if (holders == null) {
                continue;
            }
            synchronized (holders) {
                for (PageLock holder : holders) {
                    TransactionId holderTid = holder.transactionId;
                    // 自己锁自己，不算环
                    if (holderTid.equals(current)) {
                        continue;
                    }
                    // 检测到环
                    if (searchCycleByDFS(holderTid, visited)) {
                        return true;
                    }
                }
            }
        }
        // 回溯，继续其他路径
        visited.remove(current);
        return false;
    }

}
