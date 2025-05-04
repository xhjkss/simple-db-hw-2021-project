package simpledb.common;

import simpledb.storage.StringField;
import simpledb.storage.Field;
import simpledb.storage.IntField;

import java.text.ParseException;
import java.io.*;

/**
 * 表示 SimpleDB 中表字段类型的枚举类型。表字段类型是由此类定义的静态对象，因此，Type 构造函数是私有的。
 */
public enum Type implements Serializable {
    /**
     * Integer 类型
     */
    INT_TYPE() {
        @Override
        public int getLen() {
            return 4;
        }

        @Override
        public Field parse(DataInputStream dis) throws ParseException {
            try {
                // 转换为包装的 IntField 字段类型
                return new IntField(dis.readInt());
            } catch (IOException e) {
                throw new ParseException("couldn't parse", 0);
            }
        }

    },
    /**
     * String 类型
     */
    STRING_TYPE() {
        @Override
        public int getLen() {
            return STRING_LEN + 4;
        }

        @Override
        public Field parse(DataInputStream dis) throws ParseException {
            try {
                // 读取字符串长度
                int strLen = dis.readInt();
                // 读取字符串
                byte[] bs = new byte[strLen];
                dis.read(bs);
                dis.skipBytes(STRING_LEN - strLen);
                return new StringField(new String(bs), STRING_LEN);
            } catch (IOException e) {
                throw new ParseException("couldn't parse", 0);
            }
        }
    };

    public static final int STRING_LEN = 128;

    /**
     * @return 存储此类型字段所需的字节数
     */
    public abstract int getLen();

    /**
     * @param dis 要从中读取的输入流
     * @return 与此对象类型相同的 Field 对象，其内容从指定的 DataInputStream 中读取。
     * @throws ParseException 如果从输入流读取的数据不是适当的类型，则抛出该异常。
     */
    public abstract Field parse(DataInputStream dis) throws ParseException;

}
