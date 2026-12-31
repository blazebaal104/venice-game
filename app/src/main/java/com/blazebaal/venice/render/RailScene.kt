package com.blazebaal.venice.render

import android.content.Context
import com.blazebaal.venice.audio.Audio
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
    private val plan = DataInputStream(ctx.assets.open("rail/hall.bin").buffered()).use { Rail.Hall(it) }
    private val paths = DataInputStream(ctx.assets.open("rail/paths.bin").buffered()).use { input ->
        Array(7) { Rail.Path(input) }
    }
    private val parts = listOf("regional_far","fast_far","car","coach","tram","hall",
        "regional","fast","collector","door-1","door1","hall_detail","platforms","winter","regional_cab","fast_cab").map { LmModel("rail/$it.mesh") }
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
    private val calendar = java.util.Calendar.getInstance(zone)
    private var winter = false
    private var board: Mesh? = null
    private var tick = -1
    private var loaded = false

    private val priority=intArrayOf(5,0,1,14,15,12,2,3,4,6,7,9,10,8,11,13)
    fun stream(x: Float, y: Float, z: Float, override: Float,
               upload: (LmModel, Boolean, Boolean, Boolean) -> Boolean): Boolean {
        val d = hypot(x+1430f,y-817f)
        near = d < 650f || x in -4850f..-1570f && abs(y+0.805f*x+354f)<540f
        if (!near && !loaded) return false
        val now = if (Wire.shared) Wire.now().toLong() else System.currentTimeMillis()
        seconds = if (override.isFinite() && !Wire.shared) override.toDouble()*3600.0 else
            ((now + zone.getOffset(now)) % 86400000L)/1000.0
        val u=(x+1418.3f)*c+(y-756.2f)*s
        val v=-(x+1418.3f)*s+(y-756.2f)*c
        hall = u in -24f..96f && v in 4f..68f && z<11f
        if (hall) {
            calendar.timeInMillis=now
            val month=calendar.get(java.util.Calendar.MONTH)
            winter=month==11 || month==0 && calendar.get(java.util.Calendar.DAY_OF_MONTH)<=6
        } else if (board!=null) {
            board?.release()
            board=null
            tick=-1
        }
        detailed = !Settings.simple || d<145f
        var can = true
        for (i in priority) {
            val need = when(i) {
                12 -> d<235f
                13 -> hall && winter
                5 -> hall
                11 -> hall && !Settings.simple
                in 6..10 -> near && detailed
                else -> near
            }
            val keep = when(i) { 5,11,13 -> d<165f && z<18f; 12 -> d<265f; else -> near }
            if (upload(parts[i], need, keep, can)) can=false
        }
        if (near) sounds(x,y)
        loaded=near
        return !can
    }

    private var lastSecond = -1
    // Keep both nose profiles clear of the buffer struts, including at rest.
    private fun firstCar(slot: Int) = if (slot==1 || slot==3) 21f else 17f

    private fun sounds(cx: Float, cy: Float) {
        val sec=seconds.toInt()
        if (sec==lastSecond) return
        lastSecond=sec
        for (slot in Rail.tracks.indices) {
            val age=Rail.age(seconds,slot)
            if (!Rail.running(seconds,age)) continue
            if (age>=840f && age<841f && hypot(cx+1440f,cy-805f)<115f)
                Audio.event(Audio.EV_RAIL,.92f,-1440f,805f,slot.toFloat())
            val travel=Rail.distance(age)
            if (travel==0f || sec%2!=0) continue
            val path=paths[Rail.tracks[slot]]
            if (travel>path.length) continue
            var best=110f
            var px=0f
            var py=0f
            val count=if (slot==1 || slot==3) 6 else 4
            for (car in 0 until count) {
                path.sample(travel+firstCar(slot)+car*Rail.PITCH,a)
                val d=hypot(cx-a.x,cy-a.y)
                if (d<best) {
                    best=d
                    px=a.x
                    py=a.y
                }
            }
            if (best>=110f) continue
            val speed=(max(-age,age-Rail.DWELL)/40f).coerceIn(0f,1f)
            Audio.event(Audio.EV_RAIL,.85f*sqrt(speed),px,py,6f)
            if (age>=-4f && age< -2f) Audio.event(Audio.EV_RAIL,.62f,px,py,7f)
        }
    }

    // Seven-segment clock face. Only rebuild when a departure rolls over.
    private fun departures(key: Int): Mesh {
        val data=FloatArray(6*30*72)
        var k=0
        fun vertex(x: Float,z: Float) {
            data[k]=x
            data[k+1]=23.835f
            data[k+2]=z
            data[k+4]=-1f
            data[k+8]=-2.6f
            data[k+9]=1.7f
            data[k+10]=.83f
            data[k+11]=.2f
            k+=12
        }
        fun bar(x: Float,z: Float,w: Float,h: Float) {
            vertex(x,z)
            vertex(x+w,z)
            vertex(x+w,z+h)
            vertex(x,z)
            vertex(x+w,z+h)
            vertex(x,z+h)
        }
        val masks=intArrayOf(63,6,91,79,102,109,125,7,127,111)
        for (slot in Rail.tracks.indices) {
            val first=51+slot
            val next=first+max(0,(key-first+6)/6)*6
            val minutes=(if (next>=279) first else next)*5
            val z=8.24f-slot*.43f
            for (i in 0..3) {
                val x=42.56f+i*.29f+(if(i>=2) .1f else 0f)
                val n=when(i) { 0 -> minutes/600; 1 -> minutes/60%10; 2 -> minutes%60/10; else -> minutes%10 }
                val mask=masks[n]
                if (mask and 1!=0) bar(x,z+.28f,.17f,.03f)
                if (mask and 2!=0) bar(x+.14f,z+.14f,.03f,.14f)
                if (mask and 4!=0) bar(x+.14f,z,.03f,.14f)
                if (mask and 8!=0) bar(x,z,.17f,.03f)
                if (mask and 16!=0) bar(x,z,.03f,.14f)
                if (mask and 32!=0) bar(x,z+.14f,.03f,.14f)
                if (mask and 64!=0) bar(x,z+.14f,.17f,.03f)
            }
            bar(43.11f,z+.08f,.035f,.035f)
            bar(43.11f,z+.2f,.035f,.035f)
        }
        return Mesh(data.copyOf(k))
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

    private fun reverse() {
        dx=-dx
        dy=-dy
        slope=-slope
    }

    private fun drawPart(p: Program, i: Int, shift: Float=0f) {
        val mesh=parts[i].mesh ?: return
        place(p,shift)
        mesh.draw()
    }

    private fun place(p: Program, shift: Float) {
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
    }

    fun draw(p: Program, cx: Float, cy: Float, cz: Float, range: Float,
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
            if (winter) drawPart(p,13)
            if (parts[5].mesh!=null) {
                val key=(seconds/300).toInt()
                if (key!=tick) {
                    board?.release()
                    board=departures(key)
                    tick=key
                }
                board?.draw()
            }
        }
        if (hypot(cx+1450f,cy-800f)<225f) {
            x=-1450f
            y=800f
            z=0f
            dx=1f
            dy=0f
            slope=0f
            // only the stretches one sees: in view, and not behind the station
            val m=parts[12].mesh
            val runs=m?.runs
            if (runs==null) drawPart(p,12) else {
                place(p,0f)
                runs.each(model,{ bx,by,bz,r -> visible(bx,by,bz,r) && !Rail.hides(cx,cy,cz,bx,by,bz,r) }) { f,n -> m.drawRange(f,n) }
            }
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
                val at=distance+firstCar(slot)+car*Rail.PITCH
                if (at>path.length) continue
                pose(path,at,8.15f)
                val d=hypot(x-cx,y-cy)
                if (d>reach+14 || !visible(x,y,z+2,15f) || Rail.hides(cx,cy,cz,x,y,z+2f,9.5f)) continue
                if (car==0 || car==count-1) {
                    if (car==0) reverse()
                    drawPart(p,14+kind)
                    if (car==0) reverse()
                }
                val fine=detailed && d<120f && parts[6+kind].mesh!=null &&
                    parts[9].mesh!=null && parts[10].mesh!=null
                if (fine) {
                    val blend=((120f-d)/28f).coerceIn(.01f,1f)
                    if (blend<1f) p.f("uDither",blend)
                    drawPart(p,6+kind)
                    val gap=Rail.doors(age)*.79f
                    for (side in 0..1) {
                        val open=if (side==(if (slot==0) 1 else 0)) gap else 0f
                        drawPart(p,9,-open)
                        drawPart(p,10,open)
                        reverse()
                    }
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
                val localX= -6f+i*2.45f
                val localY=if(i%12==0) 11.4f else 38.3f+(i%3)*.51f
                v.x=-1418.3f+c*localX-s*localY
                v.y=756.2f+s*localX+c*localY
                v.z=plan.floor(localX,localY)
                if (!v.z.isFinite()) continue
                v.yaw=2.46f
                l.waits(v,i/4,false)
            } else {
                val slot=(i/4*3+i%4-1)%6
                val age=Rail.age(seconds,slot)
                if (!Rail.running(seconds,age) || age !in 4f..896f) continue
                val phase=i/8
                val boarding=age>450
                val walk=if (boarding) 894f-age else age-4f
                val t=(walk-phase*2f).coerceIn(0f,4f)
                if (t==0f) continue
                val dir=if(slot==0) -1f else 1f
                pose(paths[Rail.tracks[slot]],firstCar(slot)+(if (phase==4) -8f else 8f+phase*Rail.PITCH),1f,dir*(.9f+.87f*t))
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
