package simpledb.storage;

import simpledb.execution.Predicate;
import simpledb.common.Type;

import java.io.*;

/**
 * SimpleDB 中表示元组中字段的接口
 */
public interface Field extends Serializable {
    /**
     * 将表示此字段的字节写入指定的 DataOutputStream。
     *
     * @param dos – 要写入的 DataOutputStream
     * @throws IOException
     * @see DataOutputStream
     */
    void serialize(DataOutputStream dos) throws IOException;

    /**
     * 将此字段对象的值与传入的值进行比较。
     *
     * @param op    操作
     * @param value 要将此字段与之进行比较的值
     * @return 比较结果是否为 true
     */
    boolean compare(Predicate.Op op, Field value);

    /**
     * 返回此字段的类型
     * <p>
     * 请查阅:{@link Type#INT_TYPE} or {@link Type#STRING_TYPE}
     *
     * @return 此字段的类型
     */
    Type getType();

    /**
     * 该元组字段的哈希值。
     * <p>
     * 表示相同值的不同 Field 对象可能应该返回相同的 hashCode
     *
     * @return
     */
    int hashCode();

    boolean equals(Object field);

    String toString();
}
