# Shizuku starts the user service by class name in a separate shell process.
-keep class com.haruzakinatari.floatdeck.shell.ShellService {
    public <init>(...);
    *;
}
-keep class com.haruzakinatari.floatdeck.shell.IShellService { *; }
-keep class com.haruzakinatari.floatdeck.shell.IShellService$* { *; }
-keep class rikka.shizuku.** { *; }
-keep class moe.shizuku.** { *; }

-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
