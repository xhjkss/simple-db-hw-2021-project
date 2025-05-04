package simpledb.execution;

import simpledb.storage.Field;
import simpledb.storage.Tuple;

import java.io.Serializable;

/**
 * JoinPredicate（连接谓词）使用谓词比较两个元组的字段。JoinPredicate最可能被 Join（连接）运算符使用。
 */
public class JoinPredicate implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * 谓词中第一个元组的字段索引
     */
    private int field1;

    /**
     * 谓词中第二个元组的字段索引
     */
    private int field2;

    /**
     * 谓词中使用的操作符
     */
    private Predicate.Op op;

    /**
     * 构造函数 —— 创建一个基于两个元组字段的新谓词。
     *
     * @param field1 谓词中第一个元组的字段索引
     * @param field2 谓词中第二个元组的字段索引
     * @param op     要应用的操作（定义在Predicate.Op中）：
     *               Predicate.Op.GREATER_THAN（大于）
     *               Predicate.Op.LESS_THAN（小于）
     *               Predicate.Op.EQUAL（等于）
     *               Predicate.Op.GREATER_THAN_OR_EQ（大于等于）
     *               Predicate.Op.LESS_THAN_OR_EQ（小于等于）
     * @see Predicate
     */
    public JoinPredicate(int field1, Predicate.Op op, int field2) {
        this.field1 = field1;
        this.field2 = field2;
        this.op = op;
    }

    /**
     * 将谓词应用于两个指定元组。可通过 Field 的 compare 方法进行比较。
     *
     * @return 若元组满足谓词条件则返回 true，否则返回 false
     */
    public boolean filter(Tuple t1, Tuple t2) {
        return t1.getField(field1).compare(op, t2.getField(field2));
    }

    public int getField1() {
        return field1;
    }

    public int getField2() {
        return field2;
    }

    public Predicate.Op getOperator() {
        return op;
    }
}
