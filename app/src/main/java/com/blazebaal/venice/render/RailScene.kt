package com.blazebaal.venice.render

import android.content.Context
import android.opengl.GLES30.*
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
    private val lanes = DataInputStream(ctx.assets.open("rail/lanes.bin").buffered()).use { input ->
        Array(4) { Rail.Path(input) }
    }
    private val parts = listOf("hall","traffic_far","platforms","traffic","trains","hall_detail","winter")
        .map { LmModel("rail/$it.mesh") }
    // Eight ranges per vehicle, (first corner, count) before indexing. See lagoon_fleet.build.
    private val ranges = DataInputStream(ctx.assets.open("rail/traffic.bin").buffered()).use { input ->
        IntArray(15*16) { input.readInt() }.also { require(input.read() == -1) }
    }
    private val axles = floatArrayOf(3.04f,1.92f,1.92f,1.19f,1.38f,1.39f,1.87f,1.3f,1.19f)
    private val radii = floatArrayOf(.49f,.36f,.36f,.297f,.35f,.32f,.366f,.32f,.297f)
    private val trainKinds = intArrayOf(0,2,1,2,0,1) // Rock, Pop, ETR1000
    private val pitches = floatArrayOf(21.8f,21.18f,25.15f)
    private val consist = intArrayOf(5,4,8)
    private fun pitch(slot: Int) = pitches[trainKinds[slot]]

    private val a = Rail.Point()
    private val b = Rail.Point()
    private val model = FloatArray(16).apply { this[15]=1f }
    private val zone = TimeZone.getTimeZone("Europe/Rome")
    private var seconds = 0.0
    private var near = false
    private var hall = false
    private val c = cos(Math.toRadians(51.3)).toFloat()
    private val s = sin(Math.toRadians(51.3)).toFloat()
    private val calendar = java.util.Calendar.getInstance(zone)
    private var winter = false
    private var board: Mesh? = null
    private var tick = -1
    private var loaded = false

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
        var can = true
        for (i in parts.indices) {
            val need = when(i) {
                0 -> hall
                2 -> d<235f
                5 -> hall && !Settings.simple
                6 -> hall && winter
                else -> near
            }
            val keep = when(i) { 0,5,6 -> d<165f && z<18f; 2 -> d<265f; else -> near }
            if (upload(parts[i], need, keep, can)) can=false
        }
        if (near) sounds(x,y)
        loaded=near
        return !can
    }

    private var lastSecond = -1
    // Keep both nose profiles clear of the buffer struts, including at rest.
    private fun firstCar(slot: Int) = if (trainKinds[slot]==2) 14.5f else 13.5f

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
            val count=consist[trainKinds[slot]]
            for (car in 0 until count) {
                path.sample(travel+firstCar(slot)+car*pitch(slot),a)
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

    private fun section(mesh: Mesh, id: Int, part: Int) {
        val i=id*16+part*2
        mesh.drawRange(ranges[i],ranges[i+1])
    }

    private fun wheels(p: Program, m: Mesh, id: Int, at: Float, r: Float, travel: Float) {
        val angle=(travel/r)%6.2831855f
        val cs=cos(angle)
        val sn=sin(angle)
        // Rotate about the local axle, then pitch the whole frame onto the deck.
        model[0]=dx*(cs+slope*sn)
        model[1]=dy*(cs+slope*sn)
        model[2]=slope*cs-sn
        model[8]=dx*(sn-slope*cs)
        model[9]=dy*(sn-slope*cs)
        model[10]=cs+slope*sn
        model[12]=x+(at-r*slope)*dx
        model[13]=y+(at-r*slope)*dy
        model[14]=z+at*slope+r
        p.mat4("uModel",model)
        section(m,id,5)
    }

    private fun vehicle(p: Program, id: Int, d: Float, travel: Float, gap: Float=0f,
                        platform: Int=1, pickup: Boolean=false, wire: Rail.Point?=null, leading: Boolean=true) {
        val train=id<6
        val reach=if (train) (if (Settings.simple) 46f else 98f) else (if (Settings.simple) 35f else 75f)
        val m=parts[if (train) 4 else 3].mesh
        val far=parts[1].mesh
        val fade=if (m==null) 0f else if (far==null) 1f else ((reach-d)/(.22f*reach)).coerceIn(0f,1f)
        place(p,0f)
        if (fade<1f && far!=null) {
            if (fade>0f) p.f("uDither",-fade)
            section(far,id,0)
        }
        if (fade==0f || m==null) return
        if (fade<1f) p.f("uDither",fade)
        val ox=x
        val oy=y
        if (train && travel!=0f) {
            val sway=.021f*sin(travel*.21f)
            x-=dy*sway
            y+=dx*sway
            place(p,0f)
        }
        section(m,id,1)
        if (train) {
            if (id%2==1) section(m,id,if (leading) 6 else 7)
            for (side in 1 downTo -1 step 2) {
                val slide=if (platform==side) gap else 0f
                place(p,-slide)
                if (slide==0f) {
                    val left=id*16+6
                    m.drawRange(ranges[left],ranges[left+1]+ranges[left+3])
                } else {
                    section(m,id,3)
                    place(p,slide)
                    section(m,id,4)
                }
                reverse()
            }
        }
        place(p,0f)
        glEnable(GL_BLEND)
        glBlendColor(0f,0f,0f,.34f)
        glBlendFunc(GL_CONSTANT_ALPHA,GL_ONE_MINUS_CONSTANT_ALPHA)
        glDepthMask(false)
        section(m,id,2)
        glDepthMask(true)
        glBlendFunc(GL_SRC_ALPHA,GL_ONE_MINUS_SRC_ALPHA)
        glDisable(GL_BLEND)
        x=ox
        y=oy
        for (sign in -1..1 step 2) {
            if (train) {
                wheels(p,m,id,8f*sign-1.08f,.43f,travel)
                wheels(p,m,id,8f*sign+1.08f,.43f,travel)
            } else wheels(p,m,id,axles[id-6]*sign,radii[id-6],travel)
        }
        if (pickup) {
            // Centre of the shoe follows the contact path, independent of body sway.
            val oz=z
            if (wire!=null) {
                z=wire.z
                x=wire.x
                y=wire.y
            }
            place(p,0f)
            section(m,id,6)
            if (train && travel!=0f && abs(travel)%119f<1.6f) section(m,id,7)
            x=ox
            y=oy
            z=oz
        }
        if (fade<1f) p.f("uDither",0f)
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
            drawPart(p,0)
            if (!Settings.simple) drawPart(p,5)
            if (winter) drawPart(p,6)
            if (parts[0].mesh!=null) {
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
            val m=parts[2].mesh
            val runs=m?.runs
            if (runs==null) drawPart(p,2) else {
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
            val kind=trainKinds[slot]
            val count=consist[kind]
            for (car in 0 until count) {
                val at=distance+firstCar(slot)+car*pitch(slot)
                if (at>path.length) continue
                pose(path,at,8f)
                val d=hypot(x-cx,y-cy)
                if (d>reach+14 || !visible(x,y,z+2,15f) || Rail.hides(cx,cy,cz,x,y,z+2f,13f)) continue
                val cab=car==0 || car==count-1
                val dir=if (car==0) -1 else 1
                if (dir<0) reverse()
                val pickup=car==1 || kind==2 && car==6
                if (pickup) path.sample(at,a)
                vehicle(p,2*kind+(if (cab) 1 else 0),d,distance*dir,
                    if (kind==2 && car==count-1) 0f else Rail.doors(age)*.76f,
                    if (slot==0) -dir else dir,pickup,a,(age<450f)==(car==0))
            }
        }
        if (cx < -1470f) for (side in -1..1 step 2) {
            for (i in 0 until 52) {
                val outer=i<20
                val road=lanes[(side+1)+(if (outer) 0 else 1)]
                val spacing=if (outer) 20 else 32
                val phase=(if (outer) i else i-20).toDouble()/spacing
                val t=(seconds*(if (outer) 13.0 else 17.0)/road.length+phase+side*.17+1)%1
                val centre=(road.length*(if (side==1) t else 1-t)).toFloat()
                val tram=i==0
                val bus=outer && i%5==0
                for (unit in 0 until (if (tram) 4 else 1)) {
                    val id=when {
                        tram -> if (unit==0 || unit==3) 7 else 8
                        bus -> 6
                        else -> 9+(i*5+side+2)%6
                    }
                    val at=centre+(if (tram) (1.5f-unit)*6.54f*side else 0f)
                    if (at<0f || at>road.length) continue
                    val dir=if (unit==3) -side else side
                    pose(road,at,axles[id-6],dir=dir.toFloat())
                    val d=hypot(x-cx,y-cy)
                    if (d<reach && visible(x,y,z+2,if(id<9) 8f else 4f))
                        vehicle(p,id,d,at*dir,pickup=tram && unit==1)
                }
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
                val car=if (phase==4) 0 else phase
                val door=when (trainKinds[slot]) {
                    0 -> 6.34f
                    1 -> 6.3f
                    else -> if (car==0) 5.04f else 8.92f
                }
                val at=firstCar(slot)+car*pitch(slot)+(if (phase==4) -door else door)
                pose(paths[Rail.tracks[slot]],at,1f,dir*(.9f+.87f*t))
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
