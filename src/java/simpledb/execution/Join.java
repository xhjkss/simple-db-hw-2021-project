package simpledb.execution;

import simpledb.storage.*;
import simpledb.transaction.TransactionAbortedException;
import simpledb.common.DbException;

import java.util.*;
import java.util.function.Function;

/**
 * Join运算符(Join operator)实现了关系型连接操作(relational join operation)。
 */
public class Join extends Operator {

    private static final long serialVersionUID = 1L;

    /**
     * 用于连接的谓词(predicate)
     */
    private JoinPredicate joinPredicate;

    /**
     * 用于读取待连接的左外部关系(left outer relation)迭代器
     */
    private OpIterator child1;

    /**
     * 用于读取待连接的右内部关系(right inner relation)迭代器
     */
    private OpIterator child2;

    /**
     * 连接操作生成的元组描述符(tuple descriptor)。
     */
    private TupleDesc tupleDesc;

    /**
     * 连接操作生成的元组迭代器(tuple iterator)。
     */
    private TupleIterator tupleIterator;

    /**
     * 构造函数。接收两个待连接的子运算符及用于连接的谓词。
     *
     * @param p      用于连接子运算符的谓词(predicate)
     * @param child1 待连接的左外部关系(left outer relation)迭代器
     * @param child2 待连接的右内部关系(right inner relation)迭代器
     */
    public Join(JoinPredicate p, OpIterator child1, OpIterator child2) {
        this.joinPredicate = p;
        this.child1 = child1;
        this.child2 = child2;
        this.tupleDesc = TupleDesc.merge(child1.getTupleDesc(), child2.getTupleDesc());
    }

    public JoinPredicate getJoinPredicate() {
        return joinPredicate;
    }

    /**
     * @return join字段1的字段名。应当通过别名或表名进行限定。
     */
    public String getJoinField1Name() {
        return child1.getTupleDesc().getFieldName(joinPredicate.getField1());
    }

    /**
     * @return 返回join字段2的字段名。该字段名应当使用表名或别名进行限定。
     */
    public String getJoinField2Name() {
        return child2.getTupleDesc().getFieldName(joinPredicate.getField2());
    }

    /**
     * @see TupleDesc#merge(TupleDesc, TupleDesc) for possible implementation logic.
     */
    public TupleDesc getTupleDesc() {
        return tupleDesc;
    }

    public void open() throws DbException, NoSuchElementException, TransactionAbortedException {
        super.open();
        child1.open();
        child2.open();
        if (tupleIterator == null) {
            synchronized (this) {
                if (tupleIterator == null) {
                    tupleIterator = cacheBasedSortMergeJoin();
                }
            }
        }
        tupleIterator.open();
    }

    /**
     * 使用简单嵌套循环连接得到对应的元组迭代器，TODO:我认为这里的简单嵌套循环连接其实就是基于页面的块嵌套循环连接，因为元组读取时就是按照页面读取的，所以就是块嵌套循环连接
     */
    private TupleIterator simpleNestedLoopJoin() throws TransactionAbortedException, DbException {
        ArrayList<Tuple> tuples = new ArrayList<>();
        while (child1.hasNext()) {
            Tuple tuple1 = child1.next();
            while (child2.hasNext()) {
                Tuple tuple2 = child2.next();
                if (joinPredicate.filter(tuple1, tuple2)) {
                    tuples.add(mergeTuples(tuple1, tuple2));
                }
            }
            child2.rewind();
        }
        return new TupleIterator(tupleDesc, tuples);
    }

    /**
     * 使用索引嵌套循环连接得到对应的元组迭代器，TODO:索引嵌套循环连接只能应用连接谓词为等值连接的情况，不能应用范围连接
     */
    private TupleIterator indexNestedLoopJoin() throws TransactionAbortedException, DbException {
        ArrayList<Tuple> tuples = new ArrayList<>();
        HashMap<Integer, List<Tuple>> map = new HashMap<>();
        while (child2.hasNext()) {
            Tuple tuple2 = child2.next();
            int key = tuple2.getField(joinPredicate.getField2()).hashCode();
            map.computeIfAbsent(key, k -> new ArrayList<>()).add(tuple2);
        }
        while (child1.hasNext()) {
            Tuple tuple1 = child1.next();
            int key = tuple1.getField(joinPredicate.getField1()).hashCode();
            List<Tuple> matchingTuples = map.get(key);
            if (matchingTuples != null) {
                for (Tuple tuple2 : matchingTuples) {
                    Tuple newTuple = mergeTuples(tuple1, tuple2);
                    tuples.add(newTuple);
                }
            }
        }
        return new TupleIterator(tupleDesc, tuples);
    }

    /**
     * 使用基于缓存的块嵌套循环连接得到对应的元组迭代器
     */
    private TupleIterator cacheBasedBlockNestedLoopJoin() throws TransactionAbortedException, DbException {
        ArrayList<Tuple> tuples = new ArrayList<>();
        // MySQL中该算法的默认缓冲区大小
        int DEFAULT_BLOCK_CACHE_SIZE = 131072;
        // 计算缓存块能容纳左外部关系元组的数量
        int tupleSize = DEFAULT_BLOCK_CACHE_SIZE / child1.getTupleDesc().getSize();
        // 创建缓存块
        Tuple[] tupleCache = new Tuple[tupleSize];
        // 缓存块最后一个元组的索引
        int index = -1;
        child1.rewind();
        while (child1.hasNext()) {
            Tuple left = child1.next();
            tupleCache[++index] = left;
            // 如果缓冲区满了，就先处理缓存中的tuple
            if (index == tupleCache.length - 1) {
                child2.rewind();
                while (child2.hasNext()) {
                    Tuple right = child2.next();
                    for (Tuple leftInCache : tupleCache) {
                        // 如果符合条件就合并来自两个表的tuple作为一条结果
                        if (joinPredicate.filter(leftInCache, right)) {
                            Tuple result = mergeTuples(leftInCache, right);
                            tuples.add(result);
                        }
                    }
                }
                // 清空缓存块
                Arrays.fill(tupleCache, null);
                index = -1;
            }
        }
        // 处理缓冲区中剩下的tuple
        if (index >= 0 && index <= tupleCache.length - 1) {
            child2.rewind();
            while (child2.hasNext()) {
                Tuple right = child2.next();
                // TODO:注意这里要通过下标范围遍历，而不能使用for (Tuple leftInCache : tupleCache)，因为tupleCache中可能有null值
                for (int i = 0; i <= index; i++) {
                    Tuple leftInCache = tupleCache[i];
                    // 如果符合条件就合并来自两个表的tuple作为一条结果
                    if (joinPredicate.filter(leftInCache, right)) {
                        Tuple result = mergeTuples(leftInCache, right);
                        tuples.add(result);
                    }
                }
            }
            // 清空缓存块
            Arrays.fill(tupleCache, null);
        }
        return new TupleIterator(tupleDesc, tuples);
    }

    /**
     * 使用排序合并连接得到对应的元组迭代器，TODO:这里没有使用外部排序归并连接
     */
    private TupleIterator cacheBasedSortMergeJoin() throws TransactionAbortedException, DbException {
        ArrayList<Tuple> tuples = new ArrayList<>();
        // MySQL中该算法的默认缓冲区大小
        int DEFAULT_BLOCK_CACHE_SIZE = 131072;
        // 计算缓存块能容纳左外部关系元组的数量
        int tupleSize1 = DEFAULT_BLOCK_CACHE_SIZE / child1.getTupleDesc().getSize();
        // 计算缓存块能容纳右外部关系元组的数量
        int tupleSize2 = DEFAULT_BLOCK_CACHE_SIZE / child2.getTupleDesc().getSize();
        // 创建缓存块
        Tuple[] tupleCache1 = new Tuple[tupleSize1];
        Tuple[] tupleCache2 = new Tuple[tupleSize2];
        // 缓存块最后一个元组的索引
        int index1 = -1;
        int index2 = -1;
        child1.rewind();
        while (child1.hasNext()) {
            Tuple left = child1.next();
            tupleCache1[++index1] = left;
            // 如果左外部关系元组缓冲块满了，读取右内部关系元组到缓存块
            if (index1 == tupleCache1.length - 1) {
                child2.rewind();
                while (child2.hasNext()) {
                    Tuple right = child2.next();
                    tupleCache2[++index2] = right;
                    if (index2 == tupleCache2.length - 1) {
                        sortMergeJoin(tuples, tupleCache1, tupleCache2, null, null);
                        // 清空缓存块，重置tuples2数组索引
                        Arrays.fill(tupleCache2, null);
                        index2 = -1;
                    }
                }
                // 处理tuples2缓冲区中剩下的tuple，使用排序合并连接
                if (index2 >= 0 && index2 <= tupleCache2.length - 1) {
                    sortMergeJoin(tuples, tupleCache1, tupleCache2, null, index2 + 1);
                    // 清空缓存块，重置tuples2数组索引
                    Arrays.fill(tupleCache2, null);
                    index2 = -1;
                }
                // 清空缓存块，重置tuples1数组索引
                Arrays.fill(tupleCache1, null);
                index1 = -1;
            }
        }

        // TODO:处理缓冲区中剩下的tuple
        if (index1 >= 0 && index1 <= tupleCache1.length - 1) {
            boolean enableSortMergeJoin = true;
            if(enableSortMergeJoin){
                // TODO:这里使用排序合并连接
                child2.rewind();
                while (child2.hasNext()) {
                    Tuple right = child2.next();
                    tupleCache2[++index2] = right;
                    if (index2 == tupleCache2.length - 1) {
                        sortMergeJoin(tuples, tupleCache1, tupleCache2, index1 + 1, null);
                        // 清空缓存块，重置tuples2数组索引
                        Arrays.fill(tupleCache2, null);
                        index2 = -1;
                    }
                }
                // 处理tuples2缓冲区中剩下的tuple，使用排序合并连接
                if (index2 >= 0 && index2 <= tupleCache2.length - 1) {
                    sortMergeJoin(tuples, tupleCache1, tupleCache2, index1 + 1, index2 + 1);
                    // 清空缓存块，重置tuples2数组索引
                    Arrays.fill(tupleCache2, null);
                    index2 = -1;
                }
                // 清空缓存块，重置tuples1数组索引
                Arrays.fill(tupleCache1, null);
                index1 = -1;
            }else {
                // TODO:这里并没有使用排序合并连接，而是使用简单嵌套循环连接
                child2.rewind();
                while (child2.hasNext()) {
                    Tuple right = child2.next();
                    // TODO:注意这里要通过下标范围遍历，而不能使用for (Tuple leftInCache : tupleCache)，因为tupleCache中可能有null值
                    for (int i = 0; i <= index1; i++) {
                        Tuple leftInCache = tupleCache1[i];
                        // 如果符合条件就合并来自两个表的tuple作为一条结果
                        if (joinPredicate.filter(leftInCache, right)) {
                            Tuple result = mergeTuples(leftInCache, right);
                            tuples.add(result);
                        }
                    }
                }
                // 清空缓存块，重置tuples1数组索引
                Arrays.fill(tupleCache1, null);
                index1 = -1;
            }
        }
        return new TupleIterator(tupleDesc, tuples);
    }

    /**
     * 排序合并操作
     *
     * @param tuples 迭代器使用的元组列表
     * @param tuples1 待排序合并的元组数组1
     * @param tuples2 待排序合并的元组数组2
     * @param length1 待排序合并的元组数组1的实际元组长度，若为null，则使用tuples1的长度，即tuples1是满的
     * @param length2 待排序合并的元组数组2的实际元组长度，若为null，则使用tuples2的长度，即tuples2是满的
     */
    private void sortMergeJoin(ArrayList<Tuple> tuples, Tuple[] tuples1, Tuple[] tuples2, Integer length1, Integer length2) {
        // 对传入的元组进行排序
        // 获取待排序元组数组的长度
        length1 = length1 == null ? tuples1.length : length1;
        length2 = length2 == null ? tuples2.length : length2;
        // 获取元组比较的依赖的字段索引
        int field1 = joinPredicate.getField1();
        int field2 = joinPredicate.getField2();
        // 因为元组比较使用的是谓词比较，所以需要创建谓词才能进行比较
        JoinPredicate eqPredicate1 = new JoinPredicate(field1, Predicate.Op.EQUALS, field1);
        JoinPredicate eqPredicate2 = new JoinPredicate(field2, Predicate.Op.EQUALS, field2);
        JoinPredicate ltPredicate1 = new JoinPredicate(field1, Predicate.Op.LESS_THAN, field1);
        JoinPredicate ltPredicate2 = new JoinPredicate(field2, Predicate.Op.LESS_THAN, field2);
        JoinPredicate gtPredicate1 = new JoinPredicate(field1, Predicate.Op.GREATER_THAN, field1);
        JoinPredicate gtPredicate2 = new JoinPredicate(field2, Predicate.Op.GREATER_THAN, field2);
        //先对两个缓存区排序
        Comparator<Tuple> comparator1 = new Comparator<Tuple>() {
            @Override
            public int compare(Tuple o1, Tuple o2) {
                if (ltPredicate1.filter(o1, o2)) {
                    return -1;
                } else if (gtPredicate1.filter(o1, o2)) {
                    return 1;
                } else return 0;
            }
        };
        Comparator<Tuple> comparator2 = new Comparator<Tuple>() {
            @Override
            public int compare(Tuple o1, Tuple o2) {
                if (ltPredicate2.filter(o1, o2)) {
                    return -1;
                } else if (gtPredicate2.filter(o1, o2)) {
                    return 1;
                } else return 0;
            }
        };
        Arrays.sort(tuples1, 0, length1 - 1, comparator1);
        Arrays.sort(tuples2, 0, length2 - 1, comparator2);
        //两个数组的当前访问到的索引位置
        int pos1, pos2;
        switch (joinPredicate.getOperator()) {
            case EQUALS:
                pos1 = pos2 = 0;
                while (pos1 < length1 && pos2 < length2) {
                    // 获取当前访问到的元组
                    Tuple left = tuples1[pos1];
                    Tuple right = tuples2[pos2];
                    // 这2个Predicate用于来自两个数组的tuple比较，故使用field1和field2
                    JoinPredicate eqPredicate = new JoinPredicate(field1, Predicate.Op.EQUALS, field2);
                    JoinPredicate ltPredicate = new JoinPredicate(field1, Predicate.Op.LESS_THAN, field2);
                    // 找到元组连接的位置起始点
                    if (eqPredicate.filter(left, right)) {
                        // 找到元组连接的位置始末点
                        int begin1, end1, begin2, end2;
                        begin1 = pos1;
                        begin2 = pos2;
                        // 在当前位置获取tuples1中元组相等的索引范围
                        while (pos1 + 1 < length1 && eqPredicate1.filter(tuples1[pos1], tuples1[pos1 + 1])) pos1++;
                        end1 = pos1;
                        // 在当前位置获取tuples2中元组相等的索引范围
                        while (pos2 + 1 < length2 && eqPredicate2.filter(tuples2[pos2], tuples2[pos2 + 1])) pos2++;
                        end2 = pos2;
                        // 连接，加入到结果中
                        for (int i = begin1; i <= end1; i++) {
                            for (int j = begin2; j <= end2; j++) {
                                Tuple result = mergeTuples(tuples1[i], tuples2[j]);
                                tuples.add(result);
                            }
                        }
                        // TODO:处理完后，需要变更索引，处理下一个位置的对应元组
                        pos1++;
                        pos2++;
                    } else if (ltPredicate.filter(left, right)) {
                        pos1++;
                    } else {
                        pos2++;
                    }
                }
                break;
            case LESS_THAN:
            case LESS_THAN_OR_EQ:
                pos1 = 0;
                while (pos1 < length1) {
                    Tuple left = tuples1[pos1];
                    pos2 = length2 - 1;
                    while (pos2 >= 0) {
                        Tuple right = tuples2[pos2];
                        if (joinPredicate.filter(left, right)) {
                            Tuple result = mergeTuples(left, right);
                            tuples.add(result);
                        } else {
                            break;
                        }
                        pos2--;
                    }
                    pos1++;
                }
            case GREATER_THAN:
            case GREATER_THAN_OR_EQ:
                pos1 = 0;
                while (pos1 < length1) {
                    Tuple left = tuples1[pos1];
                    pos2 = 0;
                    while (pos2 < length2) {
                        Tuple right = tuples2[pos2];
                        if (joinPredicate.filter(left, right)) {
                            Tuple result = mergeTuples(left, right);
                            tuples.add(result);
                        } else {
                            break;
                        }
                        pos2++;
                    }
                    pos1++;
                }
                break;
            default:
                throw new RuntimeException("JoinPredicate is Illegal");
        }
    }



    /**
     * 合并两个元组，返回一个新的元组。
     *
     * @param left
     * @param right
     * @return
     */
    private Tuple mergeTuples(Tuple left, Tuple right) {
        Tuple result = new Tuple(tupleDesc);
        int length1 = left.getTupleDesc().numFields();
        int length2 = right.getTupleDesc().numFields();
        int i = 0;
        for (int j = 0; j < length1; j++) {
            result.setField(i++, left.getField(j));
        }
        for (int j = 0; j < length2; j++) {
            result.setField(i++, right.getField(j));
        }
        return result;
    }


    public void close() {
        super.close();
        child1.close();
        child2.close();
        tupleIterator.close();
    }

    public void rewind() throws DbException, TransactionAbortedException {
        child1.rewind();
        child2.rewind();
        tupleIterator.rewind();
    }

    /**
     * 返回连接操作生成的下一个元组，如果没有更多元组则返回null。
     * 从逻辑上说，这是r1和r2笛卡尔积中满足连接谓词的下一个元组。
     * 实现方式有多种，最简单的是嵌套循环连接(nested loops join)。
     * <p>
     * 注意：此Join实现返回的元组只是左右关系连接元组的简单拼接。
     * 因此，如果使用等值谓词，结果中会有两个连接属性的副本。
     * （如果需要，可以通过额外的投影运算符去除这些重复列。）
     * <p>
     * 例如：如果一个元组是{1,2,3}，另一个是{1,5,6}，
     * 基于第一列的等值连接，则会返回{1,2,3,1,5,6}。
     *
     * @return 下一个匹配的元组
     * @see JoinPredicate#filter
     */
    protected Tuple fetchNext() throws TransactionAbortedException, DbException {
        return tupleIterator.hasNext() ? tupleIterator.next() : null;
    }

    @Override
    public OpIterator[] getChildren() {
        return new OpIterator[]{child1, child2};
    }

    @Override
    public void setChildren(OpIterator[] children) {
        if (children.length != 2) {
            throw new IllegalArgumentException("Join operator must have two children");
        }
        this.child1 = children[0];
        this.child2 = children[1];
    }

}
