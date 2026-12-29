package com.blazebaal.venice.render

import android.content.Context
import com.blazebaal.venice.core.SantaLucia as Rail
import com.blazebaal.venice.core.TownLife
import com.blazebaal.venice.core.TownPlan
import com.blazebaal.venice.core.net.Wire
import com.blazebaal.venice.ui.Settings
import java.io.DataInputStream
import java.util.TimeZone
import kotlin.math.*

/** Shares landmark decoding and the one-transfer-per-frame budget. */
class RailScene(ctx: Context) {
    private val paths = DataInputStream(ctx.assets.open("rail/paths.bin").buffered()).use { input ->
        Array(7) { Rail.Path(input) }
    }
    private val parts = listOf("regional_far","fast_far","car","coach","tram","hall",
        "regional","fast","collector","door-1","door1","hall_detail").map { LmModel("rail/$it.mesh") }
    private val a = Rail.Point()
    private val b = Rail.Point()
    private val model = FloatArray(16).apply { this[15]=1f }
    private val zone = TimeZone.getTimeZone("Europe/Rome")
    private var seconds = 0.0
    private var near = false
    private var hall = false
    private var detailed = false
    private val c = cos(Math.toRadians(51.3)).toFloat()
    private val s = sin(Math.toRadians(51.3)).toFloat()
    private var loaded = false

    fun stream(x: Float, y: Float, z: Float, override: Float, available: Boolean,
               upload: (LmModel, Boolean, Boolean, Boolean) -> Boolean) {
        val d = hypot(x+1430f,y-817f)
        near = d < 650f || x in -4850f..-1570f && abs(y+0.805f*x+354f)<540f
        if (!near && !loaded) return
        val now = if (Wire.shared) Wire.now().toLong() else System.currentTimeMillis()
        seconds = if (override.isFinite()) override.toDouble()*3600.0 else
            ((now + zone.getOffset(now)) % 86400000L)/1000.0
        val u=(x+1418.3f)*c+(y-756.2f)*s
        val v=-(x+1418.3f)*s+(y-756.2f)*c
        hall = u in -24f..96f && v in 4f..68f && z<11f
        detailed = !Settings.simple || d<145f
        var can = available
        for (i in parts.indices) {
            val need = when(i) {
                5 -> hall
                11 -> hall && !Settings.simple
                in 6..10 -> near && detailed
                else -> near
            }
            val keep = if (i==5 || i==11) d<110f && z<18f else near
            if (upload(parts[i], need, keep, can)) can=false
        }
        loaded=near
    }

    private var x=0f
    private var y=0f
    private var z=0f
    private var dx=0f
    private var dy=0f
    private var slope=0f
    private fun pose(path: Rail.Path, at: Float, half: Float, lane: Float = 0f, dir: Float=1f) {
        path.sample(at-half,a)
        path.sample(at+half,b)
        val len=hypot(b.x-a.x,b.y-a.y).coerceAtLeast(.01f)
        dx=(b.x-a.x)/len
        dy=(b.y-a.y)/len
        x=(a.x+b.x)*.5f-lane*dy
        y=(a.y+b.y)*.5f+lane*dx
        z=(a.z+b.z)*.5f
        slope=(b.z-a.z)*dir/len
        dx*=dir
        dy*=dir
    }

    private fun drawPart(p: Program, i: Int, shift: Float=0f) {
        val mesh=parts[i].mesh ?: return
        model[0]=dx
        model[1]=dy
        model[2]=slope
        model[4]=-dy
        model[5]=dx
        model[8]=-slope*dx
        model[9]=-slope*dy
        model[10]=1f
        model[12]=x+shift*dx
        model[13]=y+shift*dy
        model[14]=z+shift*slope
        p.mat4("uModel",model)
        mesh.draw()
    }

    fun draw(p: Program, cx: Float, cy: Float, range: Float,
             visible: (Float,Float,Float,Float)->Boolean) {
        if (!near) return
        if (hall) {
            x=-1418.3f
            y=756.2f
            z=0f
            dx=c
            dy=s
            slope=0f
            drawPart(p,5)
            if (!Settings.simple) drawPart(p,11)
        }
        val reach = min(range,if (Settings.simple) 325f else 600f)
        p.f("uFadeDist",reach)
        for (slot in Rail.tracks.indices) {
            val age=Rail.age(seconds,slot)
            if (!Rail.running(seconds,age)) continue
            val path=paths[Rail.tracks[slot]]
            val distance=Rail.distance(age)
            if (distance>path.length) continue
            val kind=if (slot==1 || slot==3) 1 else 0
            val count=if (kind==1) 6 else 4
            for (car in 0 until count) {
                val at=distance+17f+car*Rail.PITCH
                if (at>path.length) continue
                pose(path,at,8.15f)
                val d=hypot(x-cx,y-cy)
                if (d>reach+14 || !visible(x,y,z+2,13f)) continue
                val fine=detailed && d<120f && parts[6+kind].mesh!=null &&
                    parts[9].mesh!=null && parts[10].mesh!=null
                if (fine) {
                    val blend=((120f-d)/28f).coerceIn(.01f,1f)
                    if (blend<1f) p.f("uDither",blend)
                    drawPart(p,6+kind)
                    val gap=Rail.doors(age)*.79f
                    drawPart(p,9,-gap)
                    drawPart(p,10,gap)
                    if (car==1) drawPart(p,8)
                    if (blend==1f) continue
                    p.f("uDither",-blend)
                }
                drawPart(p,kind)
                if (fine) p.f("uDither",0f)
            }
        }
        val road=paths[6]
        if (cx < -1470f) for (side in -1..1 step 2) {
            for (i in 0 until 52) {
                val outer=i<20
                val spacing=if (outer) 20 else 32
                val phase=(if (outer) i else i-20).toDouble()/spacing
                val t=(seconds*(if (outer) 13.0 else 17.0)/road.length+phase+side*.17+1)%1
                val at=(road.length*(if (side==1) t else 1-t)).toFloat()
                val part=if (i==0) 4 else if (outer && i%5==0) 3 else 2
                pose(road,at,if (part==4) 9f else 2f, -side*(if (outer) 6.8f else 2.6f),side.toFloat())
                if (hypot(x-cx,y-cy)<reach && visible(x,y,z+2,if(part==4) 14f else 8f)) drawPart(p,part)
            }
        }
        p.f("uFadeDist",0f)
    }

    // Add to the town batch only during draw. TownLife recycles everything left
    // in shown on update, so never let it take ownership of these instances.
    private val visitors=Array(40){TownLife.Shown()}
    private var owner: TownLife?=null
    fun passengers(l: TownLife,cx: Float,cy: Float) {
        if (!near || hypot(cx+1460f,cy-805f)>230f) return
        if (owner!==l) {
            for ((i,v) in visitors.withIndex()) v.who=l.newcomer(9100+i)
            owner=l
        }
        val limit=if (Settings.simple) 12 else visitors.size
        for (i in 0 until limit) {
            val v=visitors[i]
            v.w=0f
            v.beat=TownPlan.HOLD
            if (i%4==0) {
                if (!hall) continue
                val localX=4f+i*2.15f
                val localY=11.4f
                v.x=-1418.3f+c*localX-s*localY
                v.y=756.2f+s*localX+c*localY
                v.z=3.34f
                v.yaw=2.46f
                l.waits(v,i/4,false)
            } else {
                val slot=(i/4*3+i%4-1)%6
                val age=Rail.age(seconds,slot)
                if (!Rail.running(seconds,age) || age !in 4f..896f) continue
                val phase=i/8
                val boarding=age>450
                val walk=if (boarding) 896f-age else age-4f
                val t=(walk-phase*2f).coerceIn(0f,4f)
                if (t==0f) continue
                val dir=if(slot==0 || slot==4) -1f else 1f
                pose(paths[Rail.tracks[slot]],25f+phase%4*Rail.PITCH,1f,dir*(.9f+.87f*t))
                v.x=x
                v.y=y
                v.z=2.92f
                v.yaw=atan2(dy,dx)+dir*(if (boarding) -1.571f else 1.571f)
                if (t<4f) {
                    v.a=l.gaits(0)[0]
                    v.fa=(if (boarding) 4f-t else t)%.98f/.98f
                    v.beat=TownPlan.MOVE
                } else l.waits(v,i,false)
            }
            v.d=hypot(v.x-cx,v.y-cy)
            if (v.d<90f) l.shown.add(v)
        }
    }
}
