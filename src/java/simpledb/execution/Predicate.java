package simpledb.execution;

import simpledb.storage.Field;
import simpledb.storage.Tuple;

import java.io.Serializable;

/**
 * 断言(Predicate)将元组与指定字段(Field)值进行比较。
 */
public class Predicate implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * Field.compare 方法使用的返回码常量
     */
    public enum Op implements Serializable {
        EQUALS, GREATER_THAN, LESS_THAN, LESS_THAN_OR_EQ, GREATER_THAN_OR_EQ, LIKE, NOT_EQUALS;

        /**
         * 为便于命令行操作，通过整数值访问操作的接口。
         *
         * @param i 有效的操作(Op)索引值
         * @return
         */
        public static Op getOp(int i) {
            return values()[i];
        }

        public String toString() {
            if (this == EQUALS)
                return "=";
            if (this == GREATER_THAN)
                return ">";
            if (this == LESS_THAN)
                return "<";
            if (this == LESS_THAN_OR_EQ)
                return "<=";
            if (this == GREATER_THAN_OR_EQ)
                return ">=";
            if (this == LIKE)
                return "LIKE";
            if (this == NOT_EQUALS)
                return "<>";
            throw new IllegalStateException("impossible to reach here");
        }

    }

    /**
     * 将谓词作用于元组上时，所作用元组的字段编号
     */
    private int field;

    /**
     * 谓词中使用的操作符
     */
    private Op op;

    /**
     * 谓词中使用的操作数
     */
    private Field operand;

    /**
     * 构造函数
     *
     * @param field   用于比较的传入元组字段编号
     * @param op      用于比较的操作符
     * @param operand 与传入元组比较的字段值
     */
    public Predicate(int field, Op op, Field operand) {
        this.field = field;
        this.op = op;
        this.operand = operand;
    }

    /**
     * @return 返回字段编号
     */
    public int getField() {
        return field;
    }

    /**
     * @return 返回操作符
     */
    public Op getOp() {
        return op;
    }

    /**
     * @return 返回操作数(operand)
     */
    public Field getOperand() {
        return operand;
    }

    /**
     * 使用构造函数中指定的操作符，将构造函数中指定的元组字段编号与操作数字段进行比较。
     * 该比较可通过 Field 的 compare 方法实现。
     *
     * @param t 待比较的元组
     * @return 比较结果为真则返回 true，否则返回 false
     */
    public boolean filter(Tuple t) {
        return t.getField(field).compare(op, operand);
    }

    /**
     * @return 返回有意义的字符串表示，格式如："{f = field_id, op = op_string, operand = operand_string}"
     */
    public String toString() {
        return "{f = " + field + ", op = " + op.toString() + ", operand = " + operand.toString() + "}";
    }
}
