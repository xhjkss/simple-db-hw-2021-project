package simpledb.storage;

import simpledb.common.Type;
import simpledb.common.Utility;

import java.io.*;
import java.util.Arrays;
import java.util.List;

/**
 * HeapFileEncoder 读取逗号分隔的文本文件或接受元组数组，并将其转换为适合 simpledb 堆页面格式的二进制数据页，页被填充到指定长度，并连续写入数据文件中
 */
public class HeapFileEncoder {

    /**
     * 将指定的元组列表（仅包含整数字段）转换为二进制页面文件。
     * 输出文件的格式将按照 HeapPage 和 HeapFile 中指定的格式。
     *
     * @param tuples     元组列表，每个元组由一个整数列表表示，这些整数是该元组的字段值。
     * @param outFile    要写入数据的输出文件
     * @param npagebytes 输出文件中每页的字节数
     * @param numFields  每个 Tuple 中的字段数
     * @throws IOException 如果临时文件 或 输出文件无法打开，则抛出异常
     * @see HeapPage
     * @see HeapFile
     */
    public static void convert(List<List<Integer>> tuples, File outFile, int npagebytes, int numFields) throws IOException {
        File tempInput = File.createTempFile("tempTable", ".txt");
        tempInput.deleteOnExit();
        BufferedWriter bw = new BufferedWriter(new FileWriter(tempInput));
        for (List<Integer> tuple : tuples) {
            int writtenFields = 0;
            for (Integer field : tuple) {
                writtenFields++;
                if (writtenFields > numFields) {
                    throw new RuntimeException("Tuple has more than " + numFields + " fields: (" +
                            Utility.listToString(tuple) + ")");
                }
                bw.write(String.valueOf(field));
                if (writtenFields < numFields) {
                    bw.write(',');
                }
            }
            bw.write('\n');
        }
        bw.close();
        convert(tempInput, outFile, npagebytes, numFields);
    }

    public static void convert(File inFile, File outFile, int npagebytes,
                               int numFields) throws IOException {
        Type[] ts = new Type[numFields];
        Arrays.fill(ts, Type.INT_TYPE);
        convert(inFile, outFile, npagebytes, numFields, ts);
    }

    public static void convert(File inFile, File outFile, int npagebytes,
                               int numFields, Type[] typeAr)
            throws IOException {
        convert(inFile, outFile, npagebytes, numFields, typeAr, ',');
    }

    /**
     * 将指定的输入文本文件转换为二进制页面文件。
     * 假设输入文件的格式为(请注意，仅支持整数字段):
     * int,...,int\n int,...,int\n ...
     * 其中每行表示一个元组。
     * 输出文件的格式将按照 HeapPage 和 HeapFile 中指定的格式。
     *
     * @param inFile         要从中读取数据的输入文件
     * @param outFile        要写入数据的输出文件
     * @param npagebytes     输出文件中每页的字节数
     * @param numFields      每个输入行 或 输出元组中的字段数
     * @param typeAr         字段类型数组
     * @param fieldSeparator 字段分隔符
     * @throws IOException 如果输入 或 输出文件无法打开或遇到格式错误的输入行，则抛出异常
     * @see HeapPage
     * @see HeapFile
     */
    public static void convert(File inFile, File outFile, int npagebytes,
                               int numFields, Type[] typeAr, char fieldSeparator)
            throws IOException {

        int nrecbytes = 0;
        for (int i = 0; i < numFields; i++) {
            nrecbytes += typeAr[i].getLen();
        }
        int nrecords = (npagebytes * 8) / (nrecbytes * 8 + 1);  //floor comes for free

        //  per record, we need one bit; there are nrecords per page, so we need
        // nrecords bits, i.e., ((nrecords/32)+1) integers.
        int nheaderbytes = (nrecords / 8);
        if (nheaderbytes * 8 < nrecords)
            nheaderbytes++;  //ceiling
        int nheaderbits = nheaderbytes * 8;

        BufferedReader br = new BufferedReader(new FileReader(inFile));
        FileOutputStream os = new FileOutputStream(outFile);

        // 我们的数字位数可能不会远大于 1024 位
        char[] buf = new char[1024];

        int curpos = 0;
        int recordcount = 0;
        int npages = 0;
        int fieldNo = 0;

        ByteArrayOutputStream headerBAOS = new ByteArrayOutputStream(nheaderbytes);
        DataOutputStream headerStream = new DataOutputStream(headerBAOS);
        ByteArrayOutputStream pageBAOS = new ByteArrayOutputStream(npagebytes);
        DataOutputStream pageStream = new DataOutputStream(pageBAOS);

        boolean done = false;
        boolean first = true;
        while (!done) {
            int c = br.read();

            // Ignore Windows/Notepad special line endings
            if (c == '\r')
                continue;

            if (c == '\n') {
                if (first)
                    continue;
                recordcount++;
                first = true;
            } else
                first = false;
            if (c == fieldSeparator || c == '\n' || c == '\r') {
                String s = new String(buf, 0, curpos);
                if (typeAr[fieldNo] == Type.INT_TYPE) {
                    try {
                        pageStream.writeInt(Integer.parseInt(s.trim()));
                    } catch (NumberFormatException e) {
                        System.out.println("BAD LINE : " + s);
                    }
                } else if (typeAr[fieldNo] == Type.STRING_TYPE) {
                    s = s.trim();
                    int overflow = Type.STRING_LEN - s.length();
                    if (overflow < 0) {
                        s = s.substring(0, Type.STRING_LEN);
                    }
                    pageStream.writeInt(s.length());
                    pageStream.writeBytes(s);
                    while (overflow-- > 0)
                        pageStream.write((byte) 0);
                }
                curpos = 0;
                if (c == '\n')
                    fieldNo = 0;
                else
                    fieldNo++;

            } else if (c == -1) {
                done = true;

            } else {
                buf[curpos++] = (char) c;
                continue;
            }

            // if we wrote a full page of records, or if we're done altogether,
            // write out the header of the page.
            //
            // in the header, write a 1 for bits that correspond to records we've
            // written and 0 for empty slots.
            //
            // when we're done, also flush the page to disk, but only if it has
            // records on it.  however, if this file is empty, do flush an empty
            // page to disk.
            if (recordcount >= nrecords
                    || done && recordcount > 0
                    || done && npages == 0) {
                int i = 0;
                byte headerbyte = 0;

                for (i = 0; i < nheaderbits; i++) {
                    if (i < recordcount)
                        headerbyte |= (1 << (i % 8));

                    if (((i + 1) % 8) == 0) {
                        headerStream.writeByte(headerbyte);
                        headerbyte = 0;
                    }
                }

                if (i % 8 > 0)
                    headerStream.writeByte(headerbyte);

                // 用零填充页面的剩余部分
                for (i = 0; i < (npagebytes - (recordcount * nrecbytes + nheaderbytes)); i++)
                    pageStream.writeByte(0);

                // write header and body to file
                headerStream.flush();
                headerBAOS.writeTo(os);
                pageStream.flush();
                pageBAOS.writeTo(os);

                // reset header and body for next page
                headerBAOS = new ByteArrayOutputStream(nheaderbytes);
                headerStream = new DataOutputStream(headerBAOS);
                pageBAOS = new ByteArrayOutputStream(npagebytes);
                pageStream = new DataOutputStream(pageBAOS);

                recordcount = 0;
                npages++;
            }
        }
        br.close();
        os.close();
    }
}
