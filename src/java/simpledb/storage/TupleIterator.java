package simpledb.storage;

import simpledb.execution.OpIterator;

import java.util.*;

/**
 * 通过包装 Iterable 来实现 OpIterator<Tuple>
 */
public class TupleIterator implements OpIterator {
    private static final long serialVersionUID = 1L;
    TupleDesc td = null;
    // 迭代器，TODO:注意迭代器和元组集的类型是不一样的，其中迭代器是由元组集生成的
    Iterator<Tuple> i = null;
    // 元组集，TODO:注意迭代器和元组集的类型是不一样的，其中迭代器是由元组集生成的
    Iterable<Tuple> tuples = null;

    /**
     * 从指定的 Iterable 和指定的 Descriptors 构造一个迭代器
     *
     * @param td 元组描述符
     * @param tuples 要迭代的元组集
     */
    public TupleIterator(TupleDesc td, Iterable<Tuple> tuples) {
        this.td = td;
        this.tuples = tuples;

        // check that all tuples are the right TupleDesc
        for (Tuple t : tuples) {
            if (!t.getTupleDesc().equals(td))
                throw new IllegalArgumentException(
                        "incompatible tuple in tuple set");
        }
    }

    public void open() {
        i = tuples.iterator();
    }

    public boolean hasNext() {
        return i.hasNext();
    }

    public Tuple next() {
        return i.next();
    }

    public void rewind() {
        close();
        open();
    }

    public TupleDesc getTupleDesc() {
        return td;
    }

    public void close() {
        i = null;
    }
}
