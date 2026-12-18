package com.blazebaal.venice.core

import kotlin.math.*

/** Station courtyard facing the Piazzale Roma landings. Everything is baked into the
 *  existing tile batches. The building polygon remains the source of the roof and collision. */
internal object FerroviaCourt {
    const val SEED = -1944802429
    fun matches(b: BuildingData, t: TileData) = b.seed == SEED && b.ringSizes.firstOrNull() == 45 &&
        abs(t.ox + b.xy[54] + 1506.25f) < 0.1f && abs(t.oy + b.xy[55] - 617.8f) < 0.1f

    // Local u runs left to right as seen from the water, d points out into the square.
    private class Bay(val main: MeshBuilder, val fine: MeshBuilder, val green: MeshBuilder,
                      val ax: Float, val ay: Float, dx: Float, dy: Float) {
        val length = hypot(dx, dy)
        val c = dx / length
        val s = dy / length
        val angle = atan2(dy, dx)
        fun x(u: Float, d: Float) = ax + c*u + s*d
        fun y(u: Float, d: Float) = ay + s*u - c*d
        fun p(u: Float, d: Float, z: Float) = Vec3(x(u,d), y(u,d), Z.GROUND + z)
        fun MeshBuilder.block(u: Float, d: Float, z: Float, width: Float, depth: Float, height: Float) =
            box(x(u,d), y(u,d), Z.GROUND + z, width/2, depth/2, height/2, angle)
        fun MeshBuilder.panel(u: Float, d: Float, z: Float, width: Float, height: Float) {
            val l = u - width/2; val r = u + width/2
            val b = z - height/2; val t = z + height/2
            quad(p(l,d,b), p(r,d,b), p(r,d,t), p(l,d,t))
        }

        fun face(i: Int, height: Float) {
            val wing = i == 27
            main.mat(L.BRICK0, if (wing) 0.93f else 1.17f, if (wing) 0.79f else 1.03f, if (wing) 0.68f else 0.89f)
            main.panel(length/2, 0f, (height-3f)/2, length, height+3f)
            main.color(Palette.ISTRIAN)
            main.block(length/2, 0.08f, height-0.18f, length, 0.36f, 0.32f)
            main.block(length/2, 0.05f, 0.22f, length, 0.18f, 0.44f)
            val columns = max(1, (length / (if (wing) 3.35f else 4.25f)).roundToInt())
            val pitch = length / columns
            for (j in 0 until columns) {
                val u = (j+0.5f)*pitch
                for (row in (if (wing) 0 else 1)..4) {
                    val tall = row == 2
                    val z = when (row) { 0 -> 2.45f; 1 -> 6.7f; 2 -> 11.6f; 3 -> 16.65f; else -> 21.1f }
                    val h = if (tall) 3.85f else if (row == 0) 2.54f else 1.86f
                    val w = min(pitch*0.68f, if (wing) 1.94f else 1.58f)
                    main.color(0.82f,0.76f,0.63f)
                    main.panel(u,0.05f,z,w+0.26f,h+0.26f)
                    main.color(0.055f,0.045f,0.04f)
                    main.panel(u,0.075f,z,w,h)
                    val key = i*47 + j*17 + row*13
                    if (key % 11 == 0) main.color(0.9f,0.85f,0.6f,0.6f)
                    else main.color(0.047f,0.074f,0.108f + 0.013f*(key%5),0.66f)
                    main.panel(u,0.10f,z,w-0.14f,h-0.14f)
                    fine.color(0.036f,0.031f,0.025f)
                    fine.panel(u,0.13f,z,0.065f,h)
                    val blind = h*(0.08f+0.105f*(key%6))
                    fine.color(0.14f,0.105f,0.085f)
                    fine.panel(u,0.16f,z+(h-blind)/2,w,blind)
                    fine.color(0.78f,0.71f,0.58f)
                    fine.block(u,0.12f,z-h/2, w+0.27f,0.34f,0.115f)
                    if (tall) {
                        main.block(u,0.2f,z-h/2+0.72f,w,0.16f,0.11f)
                        for (k in -3..3) fine.bar(x(u+k*w/8f,0.2f),y(u+k*w/8f,0.2f),
                            Z.GROUND+z-h/2+0.36f,0.043f,0.045f,0.36f,angle)
                    }
                }
            }
            if (!wing) shop(i,columns) else ramp()
        }

        // Italic red window lettering, built from flat strokes so it stays legible at canal distance.
        fun letters(u: Float, z: Float, size: Float) {
            main.color(1f,0.018f,0.022f,0.18f)
            fun stroke(a: Float,b: Float,c: Float,d: Float) {
                val dx = c-a; val dy = d-b; val k = 0.098f/hypot(dx,dy)
                fun v(t: Float,h: Float) = p(u+size*(t-1.42f+h*0.19f),0.265f,z+size*(h-0.5f))
                main.quad(v(a+dy*k,b-dx*k),v(c+dy*k,d-dx*k),v(c-dy*k,d+dx*k),v(a-dy*k,b+dx*k))
            }
            stroke(0f,0f,0f,1f); stroke(0f,0.4f,0.73f,1.05f); stroke(0.27f,0.58f,0.68f,-0.04f)
            stroke(1f,0f,1f,1f); stroke(0.91f,0.92f,1.76f,0.92f); stroke(1f,0.49f,1.58f,0.49f)
            stroke(2.68f,0.83f,2.4f,0.95f); stroke(2.44f,0.95f,2.08f,0.83f)
            stroke(2.11f,0.86f,1.98f,0.51f); stroke(1.98f,0.54f,2.08f,0.18f)
            stroke(2.05f,0.2f,2.4f,0.06f); stroke(2.36f,0.06f,2.7f,0.18f)
        }

        fun shop(i: Int, columns: Int) {
            val w = length/columns
            main.color(0.026f,0.083f,0.089f,0.8f)
            main.panel(length/2,0.12f,2.23f,length,4.42f)
            main.color(0.16f,0.235f,0.25f,0.72f)
            main.panel(length/2,0.15f,3.8f,length,1.16f)
            for (j in 0 until columns) {
                val u = w*(j+0.5f)
                main.color(Palette.ISTRIAN)
                main.block(j*w,0.16f,2.24f,0.42f,0.50f,4.48f)
                main.color(0.28f,0.28f,0.25f,0.6f)
                main.block(u,0.20f,3.19f,w,0.08f,0.085f)
                main.block(u,0.20f,0.14f,w,0.08f,0.10f)
                if (i == 26 && j == 2) {
                    main.color(0.014f,0.024f,0.026f)
                    main.panel(u,0.21f,1.6f,2.62f,3.12f)
                    main.color(0.52f,0.49f,0.41f,0.6f)
                    for (k in -1..1) main.block(u+k*1.29f,0.25f,1.6f,0.055f,0.07f,3.18f)
                    letters(u,3.76f,0.83f)
                } else if (i >= 23) letters(u,2.12f,0.52f)
                fine.color(0.9f,0.85f,0.6f,0.6f)
                fine.block(u,0.46f,4.35f,0.82f,0.17f,0.05f)
            }
            main.mat(L.LEAD)
            main.block(length/2,0.34f,4.52f,length,0.85f,0.095f)
        }

        fun ramp() {
            main.mat(L.BRICK0,0.73f,0.61f,0.53f)
            main.block(11f,1.68f,0.87f,21.8f,3.14f,1.74f)
            main.color(Palette.ISTRIAN)
            main.block(11f,1.68f,1.77f,21.8f,3.2f,0.12f)
            for (d in floatArrayOf(0.11f,3.25f)) {
                main.quad(p(21.9f,d,0f),p(34f,d,0f),p(34f,d,0.06f),p(21.9f,d,1.83f))
                main.quad(p(21.9f,d-0.09f,1.86f),p(21.9f,d+0.09f,1.86f),p(34f,d+0.09f,0.09f),p(34f,d-0.09f,0.09f))
            }
            main.mat(L.MASEGNI)
            main.quad(p(21.9f,0.11f,1.83f),p(21.9f,3.25f,1.83f),p(34f,3.25f,0.06f),p(34f,0.11f,0.06f))
            for (k in 1..6) {
                fine.color(0.9f,0.85f,0.6f,0.6f)
                fine.block(k*5.8f,0.32f,4.03f,0.19f,0.24f,0.44f)
            }
        }

        fun parasol(u: Float, d: Float, open: Boolean) {
            val a = x(u,d); val b = y(u,d)
            main.color(0.20f,0.092f,0.034f)
            main.frustum(a,b,Z.GROUND,0.045f,0.036f,3.1f,6)
            main.color(0.93f,0.83f,0.62f)
            if (open) {
                main.frustum(a,b,Z.GROUND+2.55f,2.38f,0.09f,0.57f,8)
                main.frustum(a,b,Z.GROUND+2.42f,2.38f,2.38f,0.13f,8,capTop=false)
            } else main.frustum(a,b,Z.GROUND+0.83f,0.39f,0.055f,2.36f,7)
            fine.color(0.28f,0.23f,0.18f)
            fine.block(u,d,0.065f,0.56f,0.56f,0.13f)
        }

        fun table(u: Float, d: Float) {
            fine.color(0.047f,0.049f,0.042f,0.3f)
            fine.block(u,d,0.75f,0.82f,0.72f,0.06f)
            fine.block(u,d,0.36f,0.08f,0.08f,0.72f)
            fine.block(u,d,0.03f,0.47f,0.41f,0.06f)
            for (sign in intArrayOf(-1,1)) {
                val v = d+sign*0.68f
                fine.block(u,v,0.46f,0.44f,0.42f,0.045f)
                fine.block(u,v+sign*0.2f,0.75f,0.44f,0.038f,0.25f)
                for (side in intArrayOf(-1,1)) {
                    val q = u+side*0.19f
                    fine.bar(x(q,v+sign*0.18f),y(q,v+sign*0.18f),Z.GROUND+0.39f,0.018f,0.018f,0.39f,angle)
                    fine.bar(x(q,v-sign*0.18f),y(q,v-sign*0.18f),Z.GROUND+0.23f,0.018f,0.018f,0.23f,angle)
                }
            }
        }

        fun tree(u: Float, d: Float, seed: Int) {
            val a = x(u,d); val b = y(u,d)
            main.color(Palette.ISTRIAN)
            main.frustum(a,b,Z.GROUND,1.52f,1.52f,0.19f,12)
            main.mat(L.GRASS)
            main.frustum(a,b,Z.GROUND+0.19f,1.34f,1.34f,0.04f,12)
            green.color(0.18f,0.095f,0.048f)
            green.frustum(a,b,Z.GROUND+0.21f,0.23f,0.13f,3.36f,7)
            for (k in 0..3) {
                val theta = k*1.57f+seed
                val dx = cos(theta); val dy = sin(theta)
                green.color(0.17f,0.095f,0.055f)
                green.frustum(a,b,Z.GROUND+2f,0.11f,0.04f,1.84f,5,dx*0.7f,dy*0.7f)
                green.color(0.115f+0.02f*k,0.19f+0.024f*k,0.054f)
                green.blob(a+dx*1.25f,b+dy*1.25f,Z.GROUND+4.4f+k*0.23f,2.16f,0.81f,seed+k)
            }
        }
    }

    fun build(b: BuildingData, t: TileData, main: MeshBuilder, fine: MeshBuilder, green: MeshBuilder) {
        for (i in 22..27) {
            val j = i*2
            val a = b.xy[j]; val y = b.xy[j+1]
            val bay = Bay(main,fine,green,a,y,b.xy[j+2]-a,b.xy[j+3]-y)
            bay.face(i,b.height)
            when (i) {
                22 -> { bay.tree(5f,7.8f,23); bay.tree(13.5f,8.2f,47) }
                23 -> bay.tree(2.5f,9f,82)
                25 -> {
                    bay.parasol(1.4f,5.25f,true)
                    bay.table(0.36f,5.25f); bay.table(2.44f,5.25f)
                }
                26 -> {
                    bay.parasol(2.2f,5.25f,true)
                    bay.table(1.16f,5.25f); bay.table(3.24f,5.25f)
                    for (u in floatArrayOf(5.5f,7.7f,9.9f,12.1f)) {
                        bay.parasol(u,6.6f,false)
                        bay.table(u,4.84f)
                    }
                }
            }
        }
        // A stone apron fitted inside the existing quay, leaving the water mask untouched.
        val apron = arrayOf(-1551f to 647f,-1538.55f to 656.11f,-1528.75f to 638.02f,
            -1525.18f to 633.43f,-1523.56f to 631.64f,-1519.76f to 628.46f,
            -1506.25f to 617.8f,-1530.96f to 585.91f,-1532.3f to 589.7f,
            -1528.85f to 602.2f,-1542f to 625.9f,-1540.5f to 628.8f,-1542.5f to 633f)
        main.mat(L.MASEGNI,1.08f,0.93f,0.79f)
        val z = Z.GROUND + 0.028f
        for (i in apron.indices) {
            val l = apron[i]; val r = apron[(i+1)%apron.size]
            main.tri(-1523f-t.ox,619f-t.oy,z,r.first-t.ox,r.second-t.oy,z,l.first-t.ox,l.second-t.oy,z)
        }
    }
}
