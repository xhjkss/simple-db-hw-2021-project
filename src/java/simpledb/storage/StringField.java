package simpledb.storage;

import simpledb.common.Type;
import simpledb.execution.Predicate;

import java.io.*;

/**
 * 存储固定长度的单个 String 的 Field 实例
 */
public class StringField implements Field {

    private static final long serialVersionUID = 1L;

    private final String value;
    private final int maxSize;

    public String getValue() {
        return value;
    }

    /**
     * 构造函数
     *
     * @param s       此字段的值
     * @param maxSize 此字符串的最大长度
     */
    public StringField(String s, int maxSize) {
        this.maxSize = maxSize;

        if (s.length() > maxSize)
            value = s.substring(0, maxSize);
        else
            value = s;
    }

    public String toString() {
        return value;
    }

    public int hashCode() {
        return value.hashCode();
    }

    public boolean equals(Object field) {
        if (!(field instanceof StringField)) return false;
        return ((StringField) field).value.equals(value);
    }

    /**
     * 将此字符串写入 dos。总是将 maxSize + 4 字节写入传入的 dos。
     * <p>
     * 前 4 个字节是字符串长度，接下来的字节是字符串，余数用 0 填充到 maxSize。
     *
     * @param dos – 字符串的写入位置
     * @throws IOException
     */
    public void serialize(DataOutputStream dos) throws IOException {
        String s = value;
        int overflow = maxSize - s.length();
        if (overflow < 0) {
            s = s.substring(0, maxSize);
        }
        dos.writeInt(s.length());
        dos.writeBytes(s);
        while (overflow-- > 0)
            dos.write((byte) 0);
    }

    /**
     * 将指定的字段与此 Field 的值进行比较。
     * <p>
     * 返回值由 Field.compare 确定。
     *
     * @param op  操作
     * @param val 要将此字段与之进行比较的值
     * @return
     * @see Field#compare
     */
    public boolean compare(Predicate.Op op, Field val) {

        StringField iVal = (StringField) val;
        int cmpVal = value.compareTo(iVal.value);

        switch (op) {
            case EQUALS:
                return cmpVal == 0;

            case NOT_EQUALS:
                return cmpVal != 0;

            case GREATER_THAN:
                return cmpVal > 0;

            case GREATER_THAN_OR_EQ:
                return cmpVal >= 0;

            case LESS_THAN:
                return cmpVal < 0;

            case LESS_THAN_OR_EQ:
                return cmpVal <= 0;

            case LIKE:
                return value.contains(iVal.value);
        }

        return false;
    }

    /**
     * 返回此字段的 Type
     *
     * @return {@link Type#STRING_TYPE}
     */
    public Type getType() {

        return Type.STRING_TYPE;
    }
}
