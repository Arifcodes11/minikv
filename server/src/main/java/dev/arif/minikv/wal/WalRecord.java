package dev.arif.minikv.wal;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.zip.CRC32;
/**
 * One WAL record, big-endian, append-only:
 * magic 1B | lsn 8B | length 4B | op 1B | keyLen 2B | key | valLen 4B | value | crc32 4B.
 * length = bytes after the length field up to and including crc32.
 * crc32 covers everything before it. Payload conventions per op are in
 * docs/protocol.md (SET: 8B expireAt + value; EXPIRE: 8B expireAt;
 * INCR: 8B delta; DEL/FLUSHALL: empty; collection ops: length-prefixed
 * strings, see wal/Payloads).
 */
public record WalRecord(long lsn,Op op,String key,byte[] payload){
  public static final byte MAGIC=0x4B; // 'K'
  public static final int HEADER=1+8+4, MAX_RECORD=64*1024*1024;
  public enum Op{SET(1),DEL(2),INCR(3),EXPIRE(4),FLUSHALL(5),HSET(6),HDEL(7),LPUSH(8),RPUSH(9),LPOP(10),RPOP(11),SADD(12),SREM(13);
    public final byte code;Op(int c){code=(byte)c;}
    public static Op from(byte c){for(Op o:values())if(o.code==c)return o;return null;}}
  public byte[] encode(){
    byte[] k=key.getBytes(StandardCharsets.UTF_8);
    int body=1+2+k.length+4+payload.length+4;
    ByteBuffer b=ByteBuffer.allocate(HEADER+body);
    b.put(MAGIC);b.putLong(lsn);b.putInt(body);b.put(op.code);
    b.putShort((short)k.length);b.put(k);b.putInt(payload.length);b.put(payload);
    CRC32 crc=new CRC32();crc.update(b.array(),0,b.position());
    b.putInt((int)crc.getValue());return b.array();}
  /** Decode one record from buf[off..off+len); null if incomplete/corrupt. */
  public static WalRecord decode(byte[] buf,int off,int len){
    if(len<HEADER+1+2+4+4)return null;
    ByteBuffer b=ByteBuffer.wrap(buf,off,len);
    if(b.get()!=MAGIC)return null;
    long lsn=b.getLong();int body=b.getInt();
    if(body<1+2+4+4||body>MAX_RECORD||HEADER+body>len)return null;
    CRC32 crc=new CRC32();crc.update(buf,off,HEADER+body-4);
    int stored=ByteBuffer.wrap(buf,off+HEADER+body-4,4).getInt();
    if((int)crc.getValue()!=stored)return null;
    Op op=Op.from(b.get());if(op==null)return null;
    int kl=b.getShort()&0xFFFF;if(kl>4096||b.remaining()<kl+4)return null;
    byte[] k=new byte[kl];b.get(k);
    int vl=b.getInt();if(vl<0||vl>MAX_RECORD||b.remaining()<vl+4)return null;
    byte[] v=new byte[vl];b.get(v);
    return new WalRecord(lsn,op,new String(k,StandardCharsets.UTF_8),v);}
  public int encodedLength(){return HEADER+1+2+key.getBytes(StandardCharsets.UTF_8).length+4+payload.length+4;}
}
