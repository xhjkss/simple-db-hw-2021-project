package simpledb.common;

import simpledb.common.Type;
import simpledb.storage.DbFile;
import simpledb.storage.HeapFile;
import simpledb.storage.TupleDesc;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Catalog 跟踪数据库中的所有可用表及其关联的架构。
 * 目前，这是一个存根目录，必须先由用户程序填充表，然后才能使用。
 * 最终，它应该转换为从磁盘读取目录表的目录。
 * <p>
 *
 * @Threadsafe
 */
public class Catalog {

    // 建立tableid到DbFile的映射
    private HashMap<Integer, DbFile> id2file;

    // 建立tableid到表主键的映射
    private HashMap<Integer, String> id2pkey;

    // 建立tableid到表名称的映射
    private HashMap<Integer, String> id2name;

    // 建立表名称到tableid的映射
    private HashMap<String, Integer> name2id;

    /**
     * 构造函数，创建一个新的空目录
     */
    public Catalog() {
        id2file = new HashMap<>();
        id2pkey = new HashMap<>();
        id2name = new HashMap<>();
        name2id = new HashMap<>();
    }

    /**
     * 将新表添加到目录中。此表的内容存储在指定的 DbFile 中。
     *
     * @param file      要添加的表格内容。file.getId() 是此文件 或 元组描述符参数的标识符，用于调用 getTupleDesc 和 getFile 方法。
     * @param name      表的名称。可以是空字符串，不能为 null。如果存在名称冲突，请使用要添加的最后一个表作为给定名称的表。
     * @param pkeyField 主键字段的名称
     */
    public void addTable(DbFile file, String name, String pkeyField) {
        if (name == null || pkeyField == null) {
            throw new IllegalArgumentException();
        }
        int tableid = file.getId();
        if (name2id.containsKey(name)) {
            //当表名冲突时，删除之前的插入的表
            int id = name2id.get(name);
            id2file.remove(id);
            id2name.remove(id);
            id2pkey.remove(id);
            name2id.remove(name);
        }
        id2file.put(tableid, file);
        id2name.put(tableid, name);
        id2pkey.put(tableid, pkeyField);
        name2id.put(name, tableid);
    }

    public void addTable(DbFile file, String name) {
        addTable(file, name, "");
    }

    /**
     * 将新表添加到目录中。
     * 此表具有使用指定 TupleDesc 格式化的元组，其内容存储在指定的 DbFile 中。
     *
     * @param file 要添加的表格内容。file.getId() 是此文件 或 元组描述符参数的标识符，用于调用 getTupleDesc 和 getFile 方法。
     */
    public void addTable(DbFile file) {
        addTable(file, (UUID.randomUUID()).toString());
    }

    /**
     * 返回具有指定名称的表的id
     *
     * @param name 表的名称
     * @return 返回具有指定名称的表的id
     * @throws NoSuchElementException 如果表不存在，则抛出异常
     */
    public int getTableId(String name) throws NoSuchElementException {
        if (name == null || !name2id.containsKey(name)) {
            throw new NoSuchElementException();
        }
        return name2id.get(name);
    }

    /**
     * 返回指定表的元组描述符
     *
     * @param tableid 表的ID。由传递给 addTable 的 DbFile.getId() 函数指定
     * @return 指定表的元组描述符
     * @throws NoSuchElementException 如果表不存在，则抛出异常
     */
    public TupleDesc getTupleDesc(int tableid) throws NoSuchElementException {
        if (!id2file.containsKey(tableid)) {
            throw new NoSuchElementException();
        }
        return id2file.get(tableid).getTupleDesc();
    }

    /**
     * 返回可用于读取指定表内容的 DbFile。
     *
     * @param tableid 表的ID。由传递给 addTable 的 DbFile.getId() 函数指定
     * @return 可用于读取指定表内容的 DbFile
     * @throws NoSuchElementException 如果表不存在，则抛出异常
     */
    public DbFile getDatabaseFile(int tableid) throws NoSuchElementException {
        if (!id2file.containsKey(tableid)) {
            throw new NoSuchElementException();
        }
        return id2file.get(tableid);
    }

    public String getPrimaryKey(int tableid) {
        if (!id2pkey.containsKey(tableid)) {
            throw new NoSuchElementException();
        }
        return id2pkey.get(tableid);
    }

    public Iterator<Integer> tableIdIterator() {
        return id2name.keySet().iterator();
    }

    public String getTableName(int id) {
        if (!id2name.containsKey(id)) {
            throw new NoSuchElementException();
        }
        return id2name.get(id);
    }

    /**
     * 从目录中删除所有表
     */
    public void clear() {
        id2name.clear();
        id2pkey.clear();
        id2file.clear();
        name2id.clear();
    }

    /**
     * 从文件中读取元组架构信息，并在数据库中创建相应的表。
     *
     * @param catalogFile
     */
    public void loadSchema(String catalogFile) {
        String line = "";
        String baseFolder = new File(new File(catalogFile).getAbsolutePath()).getParent();
        try {
            BufferedReader br = new BufferedReader(new FileReader(catalogFile));

            while ((line = br.readLine()) != null) {
                // 假设每一行数据的格式为: name (Field Type, Field Type, ...)
                String name = line.substring(0, line.indexOf("(")).trim();
                //System.out.println("TABLE NAME: " + name);
                String fields = line.substring(line.indexOf("(") + 1, line.indexOf(")")).trim();
                String[] els = fields.split(",");
                ArrayList<String> names = new ArrayList<>();
                ArrayList<Type> types = new ArrayList<>();
                String primaryKey = "";
                for (String e : els) {
                    String[] els2 = e.trim().split(" ");
                    names.add(els2[0].trim());
                    if (els2[1].trim().equalsIgnoreCase("int"))
                        types.add(Type.INT_TYPE);
                    else if (els2[1].trim().equalsIgnoreCase("string"))
                        types.add(Type.STRING_TYPE);
                    else {
                        System.out.println("Unknown type " + els2[1]);
                        System.exit(0);
                    }
                    if (els2.length == 3) {
                        if (els2[2].trim().equals("pk"))
                            primaryKey = els2[0].trim();
                        else {
                            System.out.println("Unknown annotation " + els2[2]);
                            System.exit(0);
                        }
                    }
                }
                Type[] typeAr = types.toArray(new Type[0]);
                String[] namesAr = names.toArray(new String[0]);
                TupleDesc t = new TupleDesc(typeAr, namesAr);
                HeapFile tabHf = new HeapFile(new File(baseFolder + "/" + name + ".dat"), t);
                addTable(tabHf, name, primaryKey);
                System.out.println("Added table : " + name + " with schema " + t);
            }
        } catch (IOException e) {
            e.printStackTrace();
            System.exit(0);
        } catch (IndexOutOfBoundsException e) {
            System.out.println("Invalid catalog entry : " + line);
            System.exit(0);
        }
    }
}

