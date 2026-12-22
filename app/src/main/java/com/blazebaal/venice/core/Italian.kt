// Counting in Italian: 1 pesce, 2 pesci.
package com.blazebaal.venice.core

object Italian { fun count(n: Int, one: String, many: String) = "${String.format(java.util.Locale.ITALY, "%,d", n)} ${if (n == 1) one else many}" }
