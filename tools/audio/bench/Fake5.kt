package android.util
object Log { @JvmStatic fun w(t: String, m: String): Int { if (System.getProperty("log") != null) println("$t $m"); return 0 }
  @JvmStatic fun i(t: String, m: String): Int { if (System.getProperty("log") != null) println("$t $m"); return 0 }
  @JvmStatic fun e(t: String, m: String, x: Throwable): Int { println("ERROR $m"); x.printStackTrace(); return 0 } }
