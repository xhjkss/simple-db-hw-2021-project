
package simpledb.common;

/**
 * Debug是一个实用工具类，它封装了println语句，并允许
 * 开启或关闭更多或更少的命令行输出。
 * <p>
 * 使用系统属性更改DEBUG_LEVEL常量的值：
 * simpledb.common.Debug。例如，在命令行上，使用-Dsimpledb.Debug=x，
 * 或者简单地使用-Dsimpledb.Debug在级别0启用它。
 * 如果级别数小于或等于当前设置的DEBUG_LEVEL，
 * log(level, message, ...)方法将打印到标准输出。
 */
public class Debug {
    private static final int DEBUG_LEVEL;

    static {
        String debug = System.getProperty("simpledb.common.Debug");
        if (debug == null) {
            // No system property = disabled
            DEBUG_LEVEL = -1;
        } else if (debug.length() == 0) {
            // Empty property = level 0
            DEBUG_LEVEL = 0;
        } else {
            DEBUG_LEVEL = Integer.parseInt(debug);
        }
    }

    private static final int DEFAULT_LEVEL = 0;

    /**
     * 如果日志级别 >= level，则记录消息。使用printf。
     */
    public static void log(int level, String message, Object... args) {
        if (isEnabled(level)) {
            System.out.printf(message, args);
            System.out.println();
        }
    }

    /**
     * @return 如果正在记录该级别的日志，则返回true。
     */
    public static boolean isEnabled(int level) {
        return level <= DEBUG_LEVEL;
    }

    /**
     * @return 如果正在记录默认级别的日志，则返回true。
     */
    public static boolean isEnabled() {
        return isEnabled(DEFAULT_LEVEL);
    }

    /**
     * 在默认日志级别记录消息。
     */
    public static void log(String message, Object... args) {
        log(DEFAULT_LEVEL, message, args);
    }
}
