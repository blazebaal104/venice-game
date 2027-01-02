// What a person is doing, for anybody who isn't sitting at a wheel (render/Actor poses and draws it): the player at a job
// - fishing, rowing, carrying - and the people of the jobs. A job fills an [Act] every frame; everything moves towards what
// it says, so a change of mind is a movement, never a jump. Positions are in the frame given to Actor.update (the boat's,
// or the world's), metres, z up; angles in radians, yaw 0 = facing +x, positive to the left.
package com.blazebaal.venice.core

/** something held: the hand closes round it, every finger until it touches */
class Grip(/** the middle of the palm's hold */ val p: FloatArray, /** along the thing held (unit), from the little finger to the index */ val axis: FloatArray,
           /** out of the palm's back (unit): where the back of the hand looks */ val back: FloatArray, /** how thick it is (m) */ var radius: Float, val kind: Kind = Kind.WRAP,
           /** the hand may slip round what it holds to spare the wrist; false: nothing is really held, a gesture, and it would only wobble */ val slips: Boolean = true) {
    /** held to the head: the right or left ear, the mouth. [face] 0 the grip is where [p] says .. 1 it is [facePt] from there, [faceAxis], [faceBack] turned with the head
     *  (the head's own directions: x to the person's left, y backwards, z up), so that a phone lies on this person's ear however tall and however they look round */
    enum class Face { EAR, MOUTH }
    var face = 0f; var faceAt = Face.EAR; val facePt = FloatArray(3); val faceAxis = floatArrayOf(0f, 0f, 1f); val faceBack = floatArrayOf(-1f, 0f, 0f)
    enum class Kind { /** all fingers round a bar, a rod, an oar */ WRAP, /** thumb and two fingers: a hook, a line, a small knob */ PINCH, /** fingers hooked under an edge: a crate, a stretcher */ HOOK, /** an open palm on something */ FLAT, /** three fingers round a gun's grip, the index on the trigger (its place: core/GunHold) */ GUN }
}

class Act {
    enum class Body { STAND, SIT, /** on the right knee, the left foot in front */ KNEEL, /** on the back, the feet towards yaw */ LIE }
    /** the feet's middle on the floor (SIT: the middle of the seat's top; KNEEL: under the hips; LIE: under the hips, on the bed) */
    var x = 0f; var y = 0f; var z = 0f; var yaw = 0f
    var body = Body.STAND
    /** SIT: how high the seat is over the floor the feet are on (m) */
    var seat = 0.45f
    /** walking follows from how far x, y move: the feet step on the spot they are put, they don't slide. Up to about 1.4 m/s;
     *  a jump of up to 4 m is walked, a longer one is a cut */
    var bend = 0f            // 0 upright .. 1 hands at the floor, from hips and knees
    var twist = 0f           // the shoulders against the hips
    var lean = 0f            // forward (+) or back (-) from the ankles
    var side = 0f            // to the left (+)
    /** how far apart the feet stand (m) and how far the left is ahead */
    var stance = 0.28f; var stride = 0f
    var lookYaw = 0f; var lookPitch = 0f
    /** the height of the ground at (x, y) where it has steps, so that each foot finds its own; null: flat, at [z] */
    var ground: ((Float, Float) -> Float)? = null
    /** the height of what is over the head at (x, y): a cabin's ceiling, the top of a doorway; they stoop as far as they must. Large: the sky */
    var roof: ((Float, Float) -> Float)? = null
    /** 0..1: little room to the sides (an aisle, people on both hands): the arms stay by the body instead of swinging */
    var narrow = 0f
    /** over rails and uneven decks: the hips give way softly when a leg comes to its full length */
    var soft = false
    /** 0..1: the free arms go out to the sides to keep the balance, the one across from the foot in the air forward */ var balance = 0f
    /** a foot put exactly somewhere (over a rail, up a ladder) instead of the steps a walk makes: a new number [hold] starts foot [holdFoot] (0 left) from where it is to
     *  [holdAt] (x, y, z of the sole, yaw); [holdT] 0..1 how far it has got, [holdUp] how high it swings over both. -1: the feet walk by themselves. The hips' height is then [z] */
    var hold = -1; var holdFoot = 0; val holdAt = FloatArray(4); var holdT = 1f; var holdUp = 0.1f
    /** what each hand holds, null: it hangs, swinging with the walk. [reach]: seconds it takes to get there */
    var left: Grip? = null; var right: Grip? = null; var reach = 0.35f
    /** the one thing that [left] and [right] hold together: where the second hand goes is told once it lies in the first */ var both: GunHold? = null
    /** a recorded movement laid over all this: where in it (s), how much of it for hips and legs, and for back, head and free arms */
    var clip: Mocap.Clip? = null; var clipT = 0f; var clipLegs = 0f; var clipBack = 0f; var clipMirror = false
    /** laid on top of a recording: leaning forward (+) or back, to the left, the shoulders turned, the hips lower (m): the same person pulled at by something */ var clipLean = 0f; var clipSide = 0f; var clipTwist = 0f; var clipLow = 0f
    /** how much of the recording's share the head takes: less, and it looks where [lookYaw] says */ var clipHead = 1f
    /** somebody who stays where they stand: the feet of this recording under the hips and back of [clip], so that they don't slide from one to the next */ var stand: Mocap.Clip? = null; var standT = 0f
}
