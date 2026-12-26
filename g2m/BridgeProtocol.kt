package com.example.cubebridge

import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

object BridgeProtocol {
    // GAN Gen4 (GAN12 UI MagLev / GAN14): standard published key/IV.
    private val ganKey = hex("01024228319116072005185442111253")
    private val ganIv = hex("11033228210176272095781432120243")
    // GAN 251 UI (2x2): same Gen4 service, different root key/IV (gan2x2ui protocol).
    private val gan251Key = hex("589861fc1fecd7609f85d362be37172c")
    private val gan251Iv = hex("7f61d05275c13952082e541d8a78634d")
    // GAN V1 (GAN 356i class, Nordic UART service 6e400001) and V2 (GAN iCarry 2,
    // service 8653000A) use the official SDK default key, whose IV carries byte 0x96
    // at position 10 (the Gen4/251 server-pushed rules override it with 0x95).
    private val v1v2Key = hex("01024228319116072005185442111253")
    private val v1v2Iv = hex("11033228210176272096781432120243")
    private val moyuKey = hex("15773A5C670E2D1F17672A139B675257")
    private val moyuIv = hex("11232625862A2C3B55067F317E672157")

    /** GAN 251 UI device-name prefix check (csTimer / gan2x2ui convention). */
    fun isGan251(name: String): Boolean {
        val n = name.trim().lowercase()
        return n.startsWith("gan251") || n.startsWith("ganic251")
    }

    fun ganDecrypt(input: ByteArray, mac: ByteArray): ByteArray = ganCrypt(input, mac, false, ganKey, ganIv)
    fun ganEncrypt(input: ByteArray, mac: ByteArray): ByteArray = ganCrypt(input, mac, true, ganKey, ganIv)
    fun gan251Decrypt(input: ByteArray, mac: ByteArray): ByteArray = ganCrypt(input, mac, false, gan251Key, gan251Iv)
    fun gan251Encrypt(input: ByteArray, mac: ByteArray): ByteArray = ganCrypt(input, mac, true, gan251Key, gan251Iv)
    fun ganV1Decrypt(input: ByteArray, mac: ByteArray): ByteArray = ganCrypt(input, mac, false, v1v2Key, v1v2Iv)
    fun ganV2Decrypt(input: ByteArray, mac: ByteArray): ByteArray = ganCrypt(input, mac, false, v1v2Key, v1v2Iv)
    private fun ganCrypt(input: ByteArray, mac: ByteArray, encrypt: Boolean, baseKey: ByteArray, baseIv: ByteArray): ByteArray {
        val key = baseKey.copyOf(); val iv = baseIv.copyOf()
        for (i in 0..5) { key[i] = ((key[i].toInt() and 255) + (mac[5-i].toInt() and 255)).rem(255).toByte(); iv[i] = ((iv[i].toInt() and 255) + (mac[5-i].toInt() and 255)).rem(255).toByte() }
        val out = input.copyOf()
        fun block(off: Int, mode: Int) {
            if (off + 16 > out.size) return
            val cipher = Cipher.getInstance("AES/CBC/NoPadding")
            cipher.init(mode, SecretKeySpec(key,"AES"), IvParameterSpec(iv))
            val result = cipher.doFinal(out.copyOfRange(off,off+16)); System.arraycopy(result,0,out,off,16)
        }
        if (encrypt) { block(0,Cipher.ENCRYPT_MODE); if(out.size>16) block(out.size-16,Cipher.ENCRYPT_MODE) }
        else { if(out.size>16) block(out.size-16,Cipher.DECRYPT_MODE); block(0,Cipher.DECRYPT_MODE) }
        return out
    }

    fun moyuDecrypt(input: ByteArray, mac: ByteArray): ByteArray = moyuCrypt(input,mac,false)
    fun moyuEncrypt(input: ByteArray, mac: ByteArray): ByteArray = moyuCrypt(input,mac,true)
    private fun moyuCrypt(input: ByteArray, mac: ByteArray, encrypt: Boolean): ByteArray {
        val key=moyuKey.copyOf(); val iv=moyuIv.copyOf()
        for(i in 0..5){key[i]=((key[i].toInt() and 255)+(mac[5-i].toInt() and 255)).rem(255).toByte();iv[i]=((iv[i].toInt() and 255)+(mac[5-i].toInt() and 255)).rem(255).toByte()}
        val out=input.copyOf()
        fun block(off:Int, enc:Boolean) {
            if(off+16>out.size)return
            val blockInput=if(enc) ByteArray(16){(out[off+it].toInt() xor (iv[it].toInt() and 255)).toByte()} else out.copyOfRange(off,off+16)
            val c=Cipher.getInstance("AES/ECB/NoPadding")
            c.init(if(enc)Cipher.ENCRYPT_MODE else Cipher.DECRYPT_MODE,SecretKeySpec(key,"AES"))
            val transformed=c.doFinal(blockInput)
            for(i in 0..15) out[off+i]=if(enc) transformed[i] else (transformed[i].toInt() xor (iv[i].toInt() and 255)).toByte()
        }
        if(encrypt){block(0,true);if(out.size>16)block(out.size-16,true)}else{if(out.size>16)block(out.size-16,false);block(0,false)}
        return out
    }

    data class GanMove(val face: Int,val direction: Int,val serial: Int)
    data class GanQuaternion(val x: Double, val y: Double, val z: Double, val w: Double)
    data class GanPacket(val initialized: Boolean=false,val stateSerial: Int?=null,val moves: List<GanMove> = emptyList(),val historyMoves: List<GanMove> = emptyList(),val quaternion: GanQuaternion?=null,val message: String="")
    fun parseGanGen4(data:ByteArray):GanPacket {
        // GAN Gen4 notifications are 20-byte encrypted event messages. After
        // decryption, byte 0 is event type and byte 1 is payload length.
        if(data.size<16)return GanPacket(message="GAN 通知长度不足：${data.size}")
        fun bits(start:Int,count:Int,little:Boolean=false):Int {
            if(little && start%8==0 && count%8==0) {
                var value=0
                for(i in 0 until count/8) value=value or ((data[start/8+i].toInt() and 0xFF) shl (8*i))
                return value
            }
            var value=0
            for(i in 0 until count){val pos=start+i;val b=(data[pos/8].toInt() ushr (7-pos%8)) and 1;value=(value shl 1) or b}
            return value
        }
        val eventType=data[0].toInt() and 255
        val dataLength=data[1].toInt() and 255
        if(dataLength==0)return GanPacket()
        fun signedQuaternion(value: Int): Double {
            val magnitude = value and 0x7FFF
            return (if ((value and 0x8000) != 0) -1.0 else 1.0) * magnitude / 32767.0
        }
        return when(eventType){
            // The Gen4/251 action counter is an 8-bit value and wraps 255 -> 0.
            0xED -> GanPacket(initialized=true,stateSerial=bits(16,8,true))
            0x01 -> {
                val moves=mutableListOf<GanMove>()
                var offset=0
                while(offset+72<=data.size*8 && bits(offset,8)==0x01) {
                    val direction=bits(offset+64,2)
                    val faceCode=bits(offset+66,6)
                    var face=intArrayOf(2,32,8,1,16,4).indexOf(faceCode)
                    // GAN 251 UI has appeared with the face/power fields packed in the
                    // opposite order, or the one-hot face bits reversed. Try both.
                    if(face<0) {
                        var reversed=0
                        for(b in 0 until 6) if((faceCode and (1 shl b))!=0) reversed = reversed or (1 shl (5-b))
                        face=intArrayOf(2,32,8,1,16,4).indexOf(reversed)
                    }
                    if(face<0) {
                        val faceAlt=bits(offset+64,6)
                        val dirAlt=bits(offset+70,2)
                        face=intArrayOf(2,32,8,1,16,4).indexOf(faceAlt)
                        if(face<0) {
                            var reversed=0
                            for(b in 0 until 6) if((faceAlt and (1 shl b))!=0) reversed = reversed or (1 shl (5-b))
                            face=intArrayOf(2,32,8,1,16,4).indexOf(reversed)
                        }
                        if(face>=0) { moves.add(GanMove(face, dirAlt, bits(offset+48,8,true))); offset+=72; continue }
                    }
                    val serial=bits(offset+48,8,true)
                    if(face<0||direction>2) {
                        if(moves.isEmpty()) return GanPacket(message="GAN Gen4/251 动作字段异常：faceCode=$faceCode direction=$direction serial=$serial")
                        break
                    }
                    moves.add(GanMove(face,direction,serial))
                    offset+=72
                }
                GanPacket(moves=moves,message=moves.lastOrNull()?.let { "GAN 动作：${"URFDLB"[it.face]}${when(it.direction){1->"'";2->"2";else->""}}" }.orEmpty())
            }
            0x06 -> {
                val count=((dataLength-1)*2).coerceAtLeast(0).coerceAtMost(32)
                val startSerial=bits(24,8)
                val faceCodes=intArrayOf(1,5,3,0,4,2)
                val moves=(0 until count).mapNotNull { i ->
                    val face=faceCodes.indexOf(bits(32+4*i,3))
                    val direction=bits(35+4*i,1)
                    if(face<0) null else GanMove(face,direction,(startSerial-i) and 0xFF)
                }
                GanPacket(historyMoves=moves)
            }
            0xD1 -> GanPacket() // Move history request; response event is 0x06.
            // GAN Gen4 0xEC: qw/qx/qy/qz are 16-bit sign+magnitude values
            // beginning at bit 16, followed by three packed angular velocities.
            0xEC -> {
                val qw=signedQuaternion(bits(16,16))
                val qx=signedQuaternion(bits(32,16))
                val qy=signedQuaternion(bits(48,16))
                val qz=signedQuaternion(bits(64,16))
                val norm=kotlin.math.sqrt(qw*qw+qx*qx+qy*qy+qz*qz)
                if (norm < 0.5 || norm > 1.5) GanPacket(message="GAN 陀螺仪四元数异常，已忽略")
                else GanPacket(quaternion=GanQuaternion(qx/norm,qy/norm,qz/norm,qw/norm))
            }
            else -> GanPacket(message="收到 GAN 事件 0x%02X（长度字段 $dataLength）".format(eventType))
        }
    }

    // ---- GAN V1 / V2 (legacy protocol families) ----
    // The official CubeStation SDK parses every protocol with the same MSB-first
    // bit reader (h.ReadProtoSequence(..., true)), so the bridge reuses the same
    // bit convention. V2 frames carry head(8)+bleProtoId(8)+dataLength(8); V1
    // frames carry a 4-bit protoId in the high nibble of byte 0.

    private fun bitsMsb(data: ByteArray, start: Int, count: Int): Int {
        var value = 0
        for (i in 0 until count) {
            val pos = start + i
            if (pos >= data.size * 8) return value
            val b = (data[pos / 8].toInt() ushr (7 - pos % 8)) and 1
            value = (value shl 1) or b
        }
        return value
    }

    // GAN wire surface ids: 0..11 = U U' R R' F F' D D' L L' B B' in GAN face
    // order (URFDLB indexing). Maps to the bridge (face, direction) form.
    fun surfaceIdToMove(id: Int): GanMove? {
        if (id !in 0..11) return null
        return GanMove(face = id / 2, direction = id % 2, serial = 0)
    }

    // getSurfaceIdBy2(direction, faceOneHot): V2/V3 live-move encoding where the
    // face is a one-hot 6-bit mask (bit0=D bit1=U bit2=B bit3=F bit4=L bit5=R).
    private fun getSurfaceIdBy2(direction: Int, faceOneHot: Int): Int {
        val idx = when (faceOneHot) { 1 -> 0; 2 -> 1; 4 -> 2; 8 -> 3; 16 -> 4; 32 -> 5; else -> return -1 }
        return intArrayOf(6, 0, 10, 4, 8, 2, 7, 1, 11, 5, 9, 3)[if (direction == 0) idx else 6 + idx]
    }

    // getSurfaceIdByBy10(faceIdx, direction): V2 history encoding (3-bit face
    // index + 1-bit direction; face order D U B F L R).
    private fun getSurfaceIdByBy10(faceIdx: Int, direction: Int): Int {
        if (faceIdx !in 0..5 || direction !in 0..1) return -1
        return intArrayOf(6, 0, 10, 4, 8, 2, 7, 1, 11, 5, 9, 3)[if (direction == 0) faceIdx else 6 + faceIdx]
    }

    fun parseGanV2(data: ByteArray): GanPacket {
        if (data.size < 4) return GanPacket(message = "GEN2 通知长度不足：${data.size}")
        val protoId = data[1].toInt() and 0xFF
        val len = data[2].toInt() and 0xFF
        val limit = if (len > 0 && 24 + len * 8 <= data.size * 8) 24 + len * 8 else data.size * 8
        fun bits(start: Int, count: Int) = bitsMsb(data, start, count)
        return when (protoId) {
            1 -> { // action: time(32) + step(16) + formula(direction 2 + face 6)
                val step = bits(56, 16)
                val dir = bits(72, 2)
                val faceOneHot = bits(74, 6)
                val move = surfaceIdToMove(getSurfaceIdBy2(dir, faceOneHot))?.copy(serial = step and 0xFF)
                if (move == null) GanPacket(message = "GEN2 动作字段异常：dir=$dir face=$faceOneHot step=$step")
                else GanPacket(moves = listOf(move), message = "GEN2 动作：${"URFDLB"[move.face]}${if (move.direction == 1) "'" else ""}")
            }
            6 -> { // history: step(8) + (faceIdx 3 + direction 1) per entry
                val step = bits(24, 8)
                val moves = mutableListOf<GanMove>()
                var pos = 32
                while (pos + 4 <= limit) {
                    val faceIdx = bits(pos, 3); val dir = bits(pos + 3, 1)
                    val m = surfaceIdToMove(getSurfaceIdByBy10(faceIdx, dir))?.copy(serial = (step - moves.size) and 0xFF)
                    if (m != null) moves.add(m)
                    pos += 4
                }
                if (moves.isEmpty()) GanPacket(message = "GEN2 历史消息无有效动作")
                else GanPacket(historyMoves = moves)
            }
            7 -> GanPacket(initialized = true, message = "GEN2 设备信息已收到（model=${String(data.copyOfRange(3, minOf(8, data.size))).trim { it == '\u0000' || it == ' ' }}）")
            2 -> GanPacket(message = "GEN2 状态消息（块级编码，桥接按增量动作同步）")
            16 -> GanPacket(message = "GEN2 电量：${bits(24, 8)}%")
            9 -> GanPacket(message = "GEN2 结果消息")
            else -> GanPacket(message = "GEN2 未知事件 0x%02X".format(protoId))
        }
    }

    fun parseGanV1(data: ByteArray): GanPacket {
        if (data.size < 1) return GanPacket(message = "GEN1 通知长度不足")
        val protoId = (data[0].toInt() ushr 4) and 0x0F
        fun bits(start: Int, count: Int) = bitsMsb(data, 4 + start, count)
        return when (protoId) {
            2 -> { // action: step(8) + formula(5) + history(6x5) + duration(16) + durationHistory(6x16)
                val step = bits(0, 8)
                val formula = bits(8, 5)
                val move = surfaceIdToMove(formula)?.copy(serial = step and 0xFF)
                if (move == null) GanPacket(message = "GEN1 动作字段异常：formula=$formula step=$step")
                else GanPacket(moves = listOf(move), message = "GEN1 动作：${"URFDLB"[move.face]}${if (move.direction == 1) "'" else ""}")
            }
            1 -> { // gyroscope: dataFour1 4x(sign 1 + value 15) + angleSpeed1 + dataFour2 + angleSpeed2
                fun four(off: Int): DoubleArray {
                    val vals = DoubleArray(4)
                    for (i in 0..3) {
                        val sign = bits(off + i * 16, 1)
                        val v = bits(off + i * 16 + 1, 15)
                        vals[i] = (if (sign == 1) -1.0 else 1.0) * v / 32767.0
                    }
                    return vals
                }
                val a = four(0)
                // SDK builds Quaternion(x=a[2], y=a[1], z=a[3], w=a[0]).
                val q = GanQuaternion(x = a[2], y = a[1], z = a[3], w = a[0])
                val norm = kotlin.math.sqrt(q.w * q.w + q.x * q.x + q.y * q.y + q.z * q.z)
                if (norm < 0.5 || norm > 1.5) GanPacket(message = "GEN1 陀螺仪四元数异常，已忽略")
                else GanPacket(quaternion = GanQuaternion(q.x / norm, q.y / norm, q.z / norm, q.w / norm))
            }
            5 -> GanPacket(initialized = true, message = "GEN1 设备信息已收到")
            4 -> GanPacket(message = "GEN1 状态消息（块级编码，桥接按增量动作同步）")
            9 -> GanPacket(message = "GEN1 电量：${bits(8, 8)}%")
            14 -> GanPacket(message = "GEN1 结果消息")
            7 -> { // formula history: step(8) + 5-bit surface ids
                val step = bits(0, 8)
                val moves = mutableListOf<GanMove>()
                var pos = 8
                while (pos + 5 <= data.size * 8 - 4) {
                    val id = bits(pos, 5)
                    val m = surfaceIdToMove(id)?.copy(serial = (step - moves.size) and 0xFF)
                    if (m != null) moves.add(m)
                    pos += 5
                }
                if (moves.isEmpty()) GanPacket(message = "GEN1 公式历史无有效动作")
                else GanPacket(historyMoves = moves)
            }
            6 -> GanPacket(message = "GEN1 时长历史消息（桥接忽略）")
            3 -> GanPacket(message = "GEN1 轴角度消息（桥接忽略）")
            else -> GanPacket(message = "GEN1 未知事件 0x%X".format(protoId))
        }
    }

    // A1 sample response captured by moyu_v10_rescue for a healthy V10 AI.
    // Model name selects the cube family: WCU_MY32 = WeiLong V10 AI (3x3),
    // WCU_MY22 = WeiPo V5 AI (2x2). The WCU APP matches this string against
    // its product table to decide cube type.
    fun makeWcuInfo(model:String="WCU_MY32"):ByteArray {val p=ByteArray(20);p[0]=0xA1.toByte();val name=model.take(8).padEnd(8, ' ').toByteArray(Charsets.US_ASCII);System.arraycopy(name,0,p,1,name.size);byteArrayOf(0x02,0x01,0x02,0x0C,0xE0.toByte(),0xB1.toByte()).copyInto(p,9);return p}
    fun makeWcuBattery(level:Int=100):ByteArray {val p=ByteArray(20);p[0]=0xA4.toByte();p[1]=level.coerceIn(0,100).toByte();return p}
    /** Neutral quaternion AB frame: (w=1, x=0, -z=0, y=0), fixed-point 2^30 little-endian. */
    fun makeWcuNeutralGyroscope():ByteArray { val p=ByteArray(20); p[0]=0xAB.toByte(); p[4]=0x40; return p }
    /** Encode MoYu AB quaternion as signed Q30 little-endian (w, x, -z, y). */
    fun makeWcuGyroscope(q: GanQuaternion): ByteArray {
        // GAN axes: +X=red, +Y=blue/back, +Z=white/up. Convert to the
        // WCA-oriented MoYu frame (+X=red, +Y=white/up, +Z=blue/back).
        // This is a -90 degree rotation around X: (x,y,z) -> (x,z,-y).
        val converted = GanQuaternion(q.x, q.z, -q.y, q.w)
        val norm=kotlin.math.sqrt(converted.x*converted.x+converted.y*converted.y+converted.z*converted.z+converted.w*converted.w)
        val values=doubleArrayOf(converted.w,converted.x,-converted.z,converted.y).map { component ->
            (component/norm*1073741824.0).toLong().coerceIn(Int.MIN_VALUE.toLong(),Int.MAX_VALUE.toLong()).toInt()
        }
        val p=ByteArray(20);p[0]=0xAB.toByte()
        values.forEachIndexed { index, value ->
            for (byte in 0..3) p[1+index*4+byte]=(value ushr (8*byte)).toByte()
        }
        return p
    }
    fun makeWcuGyroscopeStatus(enabled:Boolean):ByteArray { val p=ByteArray(20); p[0]=0xAC.toByte(); p[1]=1; p[2]=(if(enabled) 1 else 0).toByte(); return p }
    fun makeWcuSolvedState(serial:Int):ByteArray {val p=ByteArray(20);p[0]=0xA3.toByte();var bit=8;for(face in 0..5)repeat(8){val value=face;for(j in 2 downTo 0){if(((value shr j) and 1)!=0){val byteIndex=bit/8;val shift=7-bit%8;p[byteIndex]=(p[byteIndex].toInt() or (1 shl shift)).toByte()};bit++}};p[19]=serial.toByte();return p}
    fun solvedFacelets(): CharArray = "U".repeat(9).plus("R".repeat(9)).plus("F".repeat(9)).plus("D".repeat(9)).plus("L".repeat(9)).plus("B".repeat(9)).toCharArray()

    /** Apply a standard GAN move to a URFDLB 54-sticker state. */
    fun applyGanMoveToFacelets(state: CharArray, face: Int, direction: Int) {
        if (state.size != 54 || face !in 0..5) return
        if (direction == 2) {
            // GAN reports a 180-degree turn as pow=2; apply two 90-degree turns.
            applyGanMoveToFacelets(state, face, 0)
            applyGanMoveToFacelets(state, face, 0)
            return
        }
        val normals = arrayOf(intArrayOf(0,1,0), intArrayOf(1,0,0), intArrayOf(0,0,1), intArrayOf(0,-1,0), intArrayOf(-1,0,0), intArrayOf(0,0,-1))
        fun geometry(index: Int): Pair<IntArray, IntArray> {
            val f = index / 9; val row = (index % 9) / 3; val col = index % 3
            val position = when (f) {
                0 -> intArrayOf(col-1, 1, row-1)       // U
                1 -> intArrayOf(1, 1-row, 1-col)       // R
                2 -> intArrayOf(col-1, 1-row, 1)       // F
                3 -> intArrayOf(col-1, -1, 1-row)      // D
                4 -> intArrayOf(-1, 1-row, col-1)      // L
                else -> intArrayOf(1-col, 1-row, -1)   // B
            }
            return position to normals[f]
        }
        fun key(position: IntArray, normal: IntArray) = "${position[0]},${position[1]},${position[2]}:${normal[0]},${normal[1]},${normal[2]}"
        val lookup = HashMap<String, Int>(54)
        for (i in 0 until 54) { val (p, n) = geometry(i); lookup[key(p,n)] = i }
        val axis = normals[face]
        val next = state.copyOf()
        val clockwise = direction == 0
        fun rotate(v: IntArray): IntArray {
            val dot = axis[0]*v[0] + axis[1]*v[1] + axis[2]*v[2]
            val cross = intArrayOf(axis[1]*v[2]-axis[2]*v[1], axis[2]*v[0]-axis[0]*v[2], axis[0]*v[1]-axis[1]*v[0])
            return IntArray(3) { i -> axis[i]*dot + if (clockwise) -cross[i] else cross[i] }
        }
        for (i in 0 until 54) {
            val (position, normal) = geometry(i)
            val layer = position[0]*axis[0] + position[1]*axis[1] + position[2]*axis[2]
            if (layer != 1) continue
            val target = lookup[key(rotate(position), rotate(normal))] ?: continue
            next[target] = state[i]
        }
        next.copyInto(state)
    }

    /** Build an A3 facelet snapshot; the wire face order is FBUDLR. */
    fun makeWcuFaceletState(facelets: CharArray, serial: Int): ByteArray {
        val p = ByteArray(20); p[0] = 0xA3.toByte()
        val wireFaces = "FBUDLR"; val positions = intArrayOf(0,1,2,3,5,6,7,8)
        var bit = 8
        for (face in wireFaces) {
            val faceOffset = "URFDLB".indexOf(face) * 9
            for (position in positions) {
                val color = wireFaces.indexOf(facelets.getOrElse(faceOffset + position) { face }).coerceIn(0,5)
                for (j in 2 downTo 0) {
                    if (((color shr j) and 1) != 0) p[bit/8] = (p[bit/8].toInt() or (1 shl (7-bit%8))).toByte()
                    bit++
                }
            }
        }
        p[19] = serial.toByte()
        return p
    }

    /**
     * Build a 2x2 (WeiPo V5 AI / WCU_MY22) A3 snapshot in the Pocket protocol.
     * The official WCU PocketCubeProcess A3 layout is [8, 24 x 3bit, 8]: exactly
     * one 3-bit colour per corner sticker, 24 facelets, then the 8-bit serial at
     * bit 80 (byte 10). Wire face order is FBUDLR; each face contributes its four
     * corners in URFDLB 54-sticker order (0, 2, 6, 8).
     */
    fun makeWcuFaceletStatePocket(facelets: CharArray, serial: Int): ByteArray {
        val p = ByteArray(20); p[0] = 0xA3.toByte()
        val wireFaces = "FBUDLR"
        val cornerPositions = intArrayOf(0,2,6,8)
        var bit = 8
        for (face in wireFaces) {
            val faceOffset = "URFDLB".indexOf(face) * 9
            for (position in cornerPositions) {
                val color = wireFaces.indexOf(facelets.getOrElse(faceOffset + position) { face }).coerceIn(0,5)
                for (j in 2 downTo 0) {
                    if (((color shr j) and 1) != 0) p[bit/8] = (p[bit/8].toInt() or (1 shl (7-bit%8))).toByte()
                    bit++
                }
            }
        }
        p[10] = serial.toByte()
        return p
    }
    /**
     * MY32 A5 contains five 16-bit move intervals, a serial, and five packed
     * 5-bit moves. Slot 0 is the newest move; later slots are progressively older.
     */
    fun makeWcuMove(serial:Int, history:List<Pair<Int,Int>>):ByteArray {
        val p=ByteArray(20);p[0]=0xA5.toByte();p[11]=serial.toByte()
        val entries=history.take(5)
        entries.forEachIndexed { index, entry ->
            val time=entry.second.coerceIn(0,65535)
            p[1+index*2]=(time ushr 8).toByte();p[2+index*2]=time.toByte()
            val code=entry.first.coerceIn(0,31)
            val start=96+index*5
            for(i in 0..4){val bit=start+i;val v=(code shr (4-i)) and 1;if(v!=0){val idx=bit/8;val sh=7-bit%8;p[idx]=(p[idx].toInt() or (1 shl sh)).toByte()}}
        }
        return p
    }

    /**
     * Pocket (2x2) A5 move, official WCU layout [8, 16x6, 8, 3x6, 3, 9, 9]
     * (151 bits): opcode, six 16-bit intervals, 8-bit serial at byte 13, then six
     * 3-bit wire codes at bit 112. Wire codes are the PocketCubeMoveType values
     * the WCU APP decodes via CubeUtils.IntToPocketCubeMove:
     * F1=0 F3=1 U1=2 U3=3 R1=4 R3=5 B1=6 B3=7 D1=8 D3=9 L1=10 L3=11.
     * There is no 180-degree wire code; a 180 turn is sent as two same-face
     * 90-degree entries by the caller.
     */
    fun makeWcuMovePocket(serial:Int, history:List<Pair<Int,Int>>):ByteArray {
        val p=ByteArray(20);p[0]=0xA5.toByte();p[13]=serial.toByte()
        val entries=history.take(6)
        entries.forEachIndexed { index, entry ->
            val time=entry.second.coerceIn(0,65535)
            p[1+index*2]=(time ushr 8).toByte();p[2+index*2]=time.toByte()
            val code=entry.first.coerceIn(0,11)
            val start=112+index*3
            for(i in 0..2){val bit=start+i;val v=(code shr (2-i)) and 1;if(v!=0){val idx=bit/8;val sh=7-bit%8;p[idx]=(p[idx].toInt() or (1 shl sh)).toByte()}}
        }
        return p
    }
    private fun hex(s:String)=ByteArray(s.length/2){s.substring(it*2,it*2+2).toInt(16).toByte()}
}
