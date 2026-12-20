package com.blazebaal.venice.render

/** Original, per-workshop geometry. Local x is depth in from the shutter, y is across the berth.
 * Float layout: position, outward normal, linear albedo and self-light. */
object GarageMeshes {
    private data class P(val x: Float,val y: Float,val z: Float)
    private class Build {
        private var v = FloatArray(24000)
        private var n=0
        private fun emit(p:P,nx:Float,ny:Float,nz:Float,col:Int, glow:Float) {
            if(n+10>v.size) v=v.copyOf(v.size*2)
            v[n++]=p.x; v[n++]=p.y; v[n++]=p.z
            v[n++]=nx; v[n++]=ny; v[n++]=nz
            v[n++]=((col shr 16 and 255)/255f).let{it*it}
            v[n++]=((col shr 8 and 255)/255f).let{it*it}
            v[n++]=((col and 255)/255f).let{it*it}; v[n++]=glow
        }
        private fun tri(a:P,b:P,c:P,col:Int,glow:Float=0f) {
            val ux=b.x-a.x; val uy=b.y-a.y; val uz=b.z-a.z
            val vx=c.x-a.x; val vy=c.y-a.y; val vz=c.z-a.z
            val x=uy*vz-uz*vy; val y=uz*vx-ux*vz; val z=ux*vy-uy*vx
            val l=kotlin.math.sqrt(x*x+y*y+z*z).coerceAtLeast(.0001f)
            emit(a,x/l,y/l,z/l,col,glow); emit(b,x/l,y/l,z/l,col,glow); emit(c,x/l,y/l,z/l,col,glow)
        }
        private fun face(a:P,b:P,c:P,d:P,col:Int,glow:Float=0f) {
            tri(a,b,c,col,glow);tri(a,c,d,col,glow)
        }
        fun box(x:Float,y:Float,z:Float,w:Float,d:Float,h:Float,col:Int,glow:Float=0f) {
            val a=P(x,y,z); val b=P(x+w,y,z); val c=P(x+w,y+d,z); val e=P(x,y+d,z)
            val u=P(x,y,z+h); val f=P(x+w,y,z+h); val g=P(x+w,y+d,z+h); val t=P(x,y+d,z+h)
            face(a,e,c,b,col,glow);face(u,f,g,t,col,glow);face(a,b,f,u,col,glow)
            face(e,t,g,c,col,glow);face(a,u,t,e,col,glow);face(b,c,g,f,col,glow)
        }
        fun pitched(lo:Float,hi:Float,half:Float,top:Float,rise:Float,col:Int,cap:Int) {
            val a=P(lo,-half,top);val b=P(hi,-half,top);val c=P(hi,half,top);val d=P(lo,half,top)
            val r=P(lo,0f,top+rise);val s=P(hi,0f,top+rise)
            face(a,b,s,r,col);face(r,s,c,d,col);face(r,s,b,a,col);face(d,c,s,r,col)
            tri(a,r,d,cap);tri(b,c,s,cap)
        }
        fun webbing(x:Float,y0:Float,z0:Float,y1:Float,z1:Float,col:Int) {
            val a=P(x-.16f,y0,z0);val b=P(x+.16f,y0,z0)
            val c=P(x+.16f,y1,z1);val d=P(x-.16f,y1,z1)
            face(a,b,c,d,col);face(d,c,b,a,col)
        }
        fun steps(x:Float,y:Float,i:Int,col:Int) {
            for(k in 0 until i) box(x+k*.31f,y,1.13f,.32f,1.2f,(k+1)*.19f,col)
        }
        fun out()=v.copyOf(n)
    }
    const val MOUTH_TOP=4.8f
    const val BAY_EDGE=3.75f
    const val HALF_WIDTH=7.6f
    const val DEPTH=21.5f
    const val GANTRY=5.8f

    fun building(kind:Int):FloatArray = Build().apply {
        val foot=when(kind){0->0x454c49;1->0x8e9794;else->0xaaa18b}
        val wall=when(kind){0->0x566d61;1->0xb9c2ba;else->0x8d4737}
        val trim=when(kind){0->0xd0ab4d;1->0x37536b;else->0x735142}
        val ceiling=when(kind){0->0x404c49;1->0x718082;else->0x664741}
        val lum=when(kind){0->0xffe6b2;1->0xe5faff;else->0xffdb9f}
        val roof=if(kind==2) 6.05f else 6.75f
        for (q in intArrayOf(-1,1)) {
            val y=if(q==1) BAY_EDGE else -HALF_WIDTH
            box(0f,y,-.55f,DEPTH,HALF_WIDTH-BAY_EDGE,1.68f,foot)
            val side=if(q==1) HALF_WIDTH-.35f else -HALF_WIDTH
            if (kind!=1) box(0f,side,1.13f,DEPTH,.35f,roof-1.13f,wall)
            else {
                box(0f,side,1.13f,DEPTH,.38f,2.4f,wall)
                box(0f,side,3.52f,DEPTH,.38f,1.65f,0x699eab,.11f)
                box(0f,side,5.17f,DEPTH,.38f,roof-5.17f,wall)
            }
            box(0f,y,1.13f,.46f,HALF_WIDTH-BAY_EDGE,roof-1.13f,wall)
            val guide=q*BAY_EDGE-(if(q>0) .06f else .10f)
            box(-.12f,guide,.06f,.24f,.16f,6.12f,trim)
            box(1f,guide,1.13f,19.5f,.14f,.10f,trim)
            for(k in 0..10) {
                val x=1.2f+k*1.65f
                if(k%2==0 || kind==1) box(x,y,.99f,.75f,HALF_WIDTH-BAY_EDGE,.14f,if(k%2==0) foot else 0x7d8e92)
                if(kind==0) {
                    for(i in 0..2) box(x+i*.46f,side-.025f,1.22f,.13f,.39f,5.27f,0x71847a)
                } else if (kind==1) box(x,side-.025f,3.4f,.085f,.44f,2.0f,trim)
            }
            for(k in 0..3) {
                val x=3.3f+k*4.5f; val lampY=q*4.15f-.12f
                box(x,lampY,roof-.72f,1.5f,.24f,.09f,lum,.85f)
                if(kind==0 || k%2==1) box(x,side-.04f,1.13f,.18f,.46f,roof-1.13f,trim)
                val safeY=q*3.92f-.065f
                for(j in 0..7) box(x+j*.19f,safeY,1.129f,.095f,.13f,.012f,0xe5be52)
            }
        }
        box(.03f,-7.6f,MOUTH_TOP,.43f,15.2f,roof-MOUTH_TOP,wall)
        box(-.22f,-3.85f,MOUTH_TOP-.03f,.30f,7.7f,.28f,trim)
        box(21.10f,-7.6f,-.5f,.4f,15.2f,roof+.5f,wall)
        box(18.9f,-3.75f,-.55f,2.2f,7.5f,1.64f,foot)
        when(kind) {
            0 -> { // Low steel slipway shed; sawtooth roof monitors, hot-work benches, mesh yard fence.
                pitched(-.38f,21.8f,7.9f,roof,.88f,0x758680,0x4c5c53)
                for(x in listOf(4f,10f,16f)) box(x,-7.2f,roof+.26f,1.4f,14.4f,.35f,0x5c7370)
                for(k in 0..9) { val y=-7.6f+k*.39f; box(-.12f,y,1.18f,.13f,.07f,4.7f,0x789181) }
                for(k in 0..9) box(4f+k*.54f,6.56f,1.13f,.042f,.08f,2.2f,0x526266)
                for(k in 0..7) box(4f,6.56f,1.37f+k*.27f,5.2f,.045f,.021f,0x69787b)
                box(3.2f,-7.1f,1.13f,5.3f,1.02f,.9f,0x415853)
                box(3.1f,-7.18f,2.03f,5.55f,1.15f,.12f,0xa68158)
                box(14.5f,5.75f,1.13f,3.65f,1.55f,2.75f,0xa4874b)
                box(18.2f,-6.8f,1.13f,2.3f,1.6f,1.7f,0x9e3430)
                // Outside travel lift parked on the rear transfer apron.
                box(21.3f,2.0f,-.45f,5.2f,5.0f,1.58f,foot)
                for(x in listOf(22.15f,25.15f)) {
                    for(y in listOf(2.55f,6.20f)) {
                        box(x,y,1.12f,.46f,.48f,.44f,0x262b2c)
                        box(x+.10f,y+.09f,1.5f,.28f,.29f,3.34f,trim)
                    }
                    box(x+.06f,2.55f,4.76f,.40f,4.1f,.32f,trim)
                }
            }
            1 -> { // Stacked clean-room frontage, ribbed polycarbonate, separated paint/extraction room.
                box(-.65f,-7.9f,roof,22.7f,15.8f,.44f,0x687679)
                box(.25f,-7.5f,roof+.43f,8.0f,15f,.47f,wall)
                box(-.12f,-7.49f,5.29f,.22f,14.98f,1.25f,0x70adb6,.16f)
                for(i in 0..36) box(-.18f,-7.3f+i*.41f,5.25f,.18f,.038f,1.34f,0x98b9bd)
                box(11.9f,4.9f,1.13f,7.3f,2.56f,2.55f,0xaec9c8)
                for(i in 0..7) box(12f+i*.88f,4.89f,1.41f,.68f,.024f,1.68f,0x537a83,.08f)
                for(i in 0..4) box(15f+i*.75f,-7.15f,1.13f,.61f,1.02f,2.35f,0xb4bdc4)
                box(5f,-7.1f,1.13f,3.8f,1.37f,1.04f,trim)
                box(13.9f,5.38f,roof+.45f,4.1f,1.55f,.81f,0x596970)
                // Screened service entrance, separate from the wet shutter.
                box(21.5f,-7.45f,-.48f,3.4f,4.9f,1.59f,foot)
                box(21.2f,-7.60f,3.31f,3.83f,4.63f,.19f,0x5d8791)
                for(i in 0..15) box(21.33f+i*.23f,-7.40f,1.14f,.065f,.13f,2.2f,trim)
            }
            else -> { // Brick squero; terracotta gable, timber loft, boat ribs along the dry deck.
                pitched(-.49f,21.85f,7.86f,roof,2.18f,0x9d503c,wall)
                for(k in 0..14) {
                    val zz=1.22f+k*.26f
                    val off=if(k%2==0)0f else .11f
                    for(i in 0..12) {
                        val y=-7.54f+i*.305f+off
                        if(y< -3.76f) box(-.055f,y,zz,.057f,.25f,.19f,if((i+k)%4==0)0xaf6148 else 0x9c5440)
                        if(-y>3.76f) box(-.055f,-y-.24f,zz,.057f,.25f,.19f,if((i+k)%4==0)0xa8634f else 0x96503d)
                    }
                }
                box(11.8f,-7.32f,3.73f,8.9f,2.84f,.26f,trim)
                steps(8f,-7.0f,11,0x936b47)
                for(i in 0..8) box(12.1f+i*.95f,-4.58f,3.95f,.10f,.10f,.96f,0x6a4832)
                box(12.0f,-4.58f,4.85f,8.6f,.11f,.12f,trim)
                for(i in 0..6) {
                    val x=5f+i*1.7f
                    box(x,5.63f,1.13f,.18f,.24f,2.45f,0xad8758)
                    box(x,5.56f,3.5f,.18f,1.29f,.13f,0xb2915d)
                }
                box(15.3f,5.5f,1.13f,3.6f,1.38f,.9f,0x8e6846)
                // Istrian threshold blocks and the little dry footbridge at the back.
                box(21.2f,-4.05f,.89f,5.9f,2.5f,.25f,0xab9d80)
                for(i in 0..5) box(21.35f+i*.96f,-4.04f,1.14f,.09f,.10f,.81f,0x665144)
                box(21.31f,-4.05f,1.93f,5.81f,.15f,.12f,0x665144)
            }
        }
        // Runways and hoist support. Each site's hardware has its own rail and frame treatment.
        for(side in listOf(-4.55f,4.55f)) {
            box(2.7f,side-.10f,GANTRY,.1f+17.6f,.20f,.23f,trim)
            for(x in listOf(5.3f,18.1f)) box(x,side-.08f,1.13f,.27f,.24f,GANTRY-1.13f,trim)
        }
        for(k in 0..2) box(4.5f+k*5.2f,-4.8f,roof-.40f,.16f,9.6f,.24f,ceiling)
    }.out()

    fun shutter(kind:Int):FloatArray=Build().apply {
        val slat=when(kind){0->0x728580;1->0x90a7ae;else->0x5e686b}
        box(-.07f,-3.68f,.12f,.18f,7.36f,4.66f,slat)
        for(i in 0..17) box(-.115f,-3.68f,.17f+i*.253f,.10f,7.36f,.044f,if(i%5==0)0x3f5154 else slat)
        for(i in 0..20) box(-.12f,-3.68f+i*.35f,.13f,.12f,.17f,.11f,if(i%2==0)0xd7b754 else 0x33373a)
    }.out()
    fun carriage(kind:Int):FloatArray=Build().apply {
        val col=when(kind){0->0xcf9f43;1->0x416275;else->0x546052}
        for(dx in listOf(-1.6f,1.6f)) {
            box(dx-.15f,-4.57f,GANTRY-.17f,.30f,9.14f,.28f,col)
            for(y in listOf(-1.48f,1.30f)) box(dx-.28f,y,GANTRY-.37f,.56f,.6f,.42f,col)
        }
    }.out()
    fun sling(halfLength:Float,halfBeam:Float,boatZ:Float,rig:Float):FloatArray=Build().apply {
        val line=0x53585a; val strap=0x2d8079
        val z=boatZ+(1f-rig)*3.1f
        for(i in 0..1) {
            val x=if(i==0)-halfLength*.51f else halfLength*.51f
            // The forward sling is narrower and sits higher on the rising bow.
            val b=halfBeam*(if(i==0)1.03f else .81f)+.10f
            val keel=z+if(i==0) .012f else .61f
            val side=keel+if(i==0).43f else .34f
            val nodes=arrayOf(-b to side,-b*.96f to keel+.195f,-b*.74f to keel+.09f,
                -b*.34f to keel+.034f,0f to keel,b*.34f to keel+.034f,b*.74f to keel+.09f,
                b*.96f to keel+.195f,b to side)
            for(k in 0 until nodes.lastIndex) {
                val (y0,z0)=nodes[k];val (y1,z1)=nodes[k+1]
                webbing(x,y0,z0,y1,z1,strap)
            }
            val dz=(GANTRY-side).coerceAtLeast(.10f)
            for(y in listOf(-b,b)) box(x-.022f,y-.022f,side,.044f,.044f,dz,line)
        }
    }.out()
    fun worker(style:Int,legShift:Float=0f):FloatArray=Build().apply {
        val cloth=when(style){0->0xc69141;1->0x3d6478;else->0x73865c}
        box(-.18f,-.19f,.81f,.36f,.38f,.57f,cloth)
        box(-.13f,-.12f,1.39f,.26f,.24f,.25f,0xbd8568)
        box(-.17f,-.15f,1.62f,.34f,.30f,.13f,if(style==1)0xe1e6d6 else 0xe9b84e)
        for(q in intArrayOf(-1,1)){
            box(-.10f+q*legShift,q*.105f-.07f,.06f,.20f,.14f,.76f,0x333c48)
            box(-.16f+q*legShift,q*.105f-.075f,0f,.26f,.15f,.13f,0x2d2c2a)
            box(-.13f-q*legShift*.55f,q*.256f-.072f,.73f,.21f,.145f,.59f,cloth)
        }
    }.out()
}
