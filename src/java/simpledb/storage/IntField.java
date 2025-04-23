package simpledb.storage;

import simpledb.execution.Predicate;
import simpledb.common.Type;

import java.io.*;

/**
 * 存储单个整数的 Field 实例
 */
public class IntField implements Field {

    private static final long serialVersionUID = 1L;

    private final int value;

    public int getValue() {
        return value;
    }

    /**
     * 构造函数
     *
     * @param i 此字段的值
     */
    public IntField(int i) {
        value = i;
    }

    public String toString() {
        return Integer.toString(value);
    }

    public int hashCode() {
        return value;
    }

    public boolean equals(Object field) {
        if (!(field instanceof IntField)) return false;
        return ((IntField) field).value == value;
    }

    public void serialize(DataOutputStream dos) throws IOException {
        dos.writeInt(value);
    }

    /**
     * 将指定的字段与此 Field 的值进行比较。返回值由 Field.compare 确定
     *
     * @param op  操作
     * @param val 要将此字段与之进行比较的值
     * @return
     * @see Field#compare
     */
    public boolean compare(Predicate.Op op, Field val) {

        IntField iVal = (IntField) val;

        switch (op) {
            case EQUALS:
            case LIKE:
                return value == iVal.value;
            case NOT_EQUALS:
                return value != iVal.value;
            case GREATER_THAN:
                return value > iVal.value;
            case GREATER_THAN_OR_EQ:
                return value >= iVal.value;
            case LESS_THAN:
                return value < iVal.value;
            case LESS_THAN_OR_EQ:
                return value <= iVal.value;
        }

        return false;
    }

    /**
     * 返回此字段的 Type
     *
     * @return {@link Type#INT_TYPE}
     */
    public Type getType() {
        return Type.INT_TYPE;
    }
}
