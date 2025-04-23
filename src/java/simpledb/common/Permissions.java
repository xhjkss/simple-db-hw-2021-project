package simpledb.common;


/**
 * 表示对关系表 或 文件的请求权限的类。
 * Private 构造函数，其中包含两个静态对象 READ_ONLY 和 READ_WRITE，分别表示两个级别的权限。
 */
public enum Permissions {
    READ_ONLY, READ_WRITE
}
