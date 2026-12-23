package org.dotabyss.player;

import java.io.*;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** UnityFS 8, LZ4/LZ4HC, little-endian SerializedFile 22. */
final class UnityBundle {
    static final int LIMIT = 48 << 20;
    static void check(boolean ok) throws IOException {
        if (!ok) throw new IOException("Unity 文件格式异常或版本不兼容");
    }
    static String zero(ByteBuffer b) throws IOException {
        int start = b.position();
        while (b.get() != 0) check(b.position()-start < 1024);
        return new String(b.array(), b.arrayOffset()+start, b.position()-start-1, StandardCharsets.UTF_8);
    }
    static void align(ByteBuffer b, int size) {
        b.position((b.position()+size-1) & -size);
    }
    static int length(ByteBuffer b, int n) throws IOException {
        if (n==15) {
            int x;
            do { x=b.get()&255; n+=x; check(n<=LIMIT); } while (x==255);
        }
        return n;
    }
    static void block(ByteBuffer src, int packed, int size, int flags, ByteBuffer out) throws IOException {
        check(packed>=0 && packed<=src.remaining() && size>=0 && size<=out.remaining());
        ByteBuffer b=src.slice().order(ByteOrder.LITTLE_ENDIAN);
        b.limit(packed);
        src.position(src.position()+packed);
        int start=out.position(), end=start+size;
        int codec=flags&63;
        if (codec==0) out.put(b);
        else {
            check(codec==2 || codec==3);
            while (b.hasRemaining()) {
                int token=b.get()&255, n=length(b,token>>>4);
                check(n<=b.remaining() && out.position()+n<=end);
                out.put(b.array(),b.arrayOffset()+b.position(),n);
                b.position(b.position()+n);
                if (!b.hasRemaining()) break;
                int distance=b.getShort()&65535;
                int count=length(b,token&15)+4;
                check(distance>0 && distance<=out.position()-start && out.position()+count<=end);
                int pos=out.position(), offset=out.arrayOffset()+pos;
                byte[] bytes=out.array();
                for(int j=0;j<count;j++) bytes[offset+j]=bytes[offset+j-distance];
                out.position(pos+count);
            }
        }
        check(out.position()==end);
    }

    interface Visitor { void read(int type, ByteBuffer data) throws IOException; }
    interface ObjectVisitor { void read(long id,int type,ByteBuffer data) throws IOException; }
    static void unpack(byte[] file, Visitor visitor) throws IOException {
        unpack(file,(id,type,data)->visitor.read(type,data));
    }
    static void unpack(byte[] file, ObjectVisitor visitor) throws IOException {
        ByteBuffer b=ByteBuffer.wrap(file);
        check(zero(b).equals("UnityFS") && b.getInt()==8);
        zero(b); zero(b);
        check(b.getLong()==file.length);
        int packed=b.getInt(), size=b.getInt(), flags=b.getInt();
        check(size>0 && size<=1<<20 && (flags&128)==0);
        align(b,16);
        ByteBuffer info=ByteBuffer.allocate(size);
        block(b,packed,size,flags,info);
        if ((flags&512)!=0) align(b,16);
        info.position(16);
        int blocks=info.getInt(), total=0;
        check(blocks>0 && blocks<=8192);
        for(int i=0;i<blocks;i++) {
            int len=info.getInt(20+i*10);
            check(len>=0 && len<=LIMIT-total);
            total+=len;
        }
        ByteBuffer data=ByteBuffer.allocate(total);
        for(int i=0;i<blocks;i++) {
            int len=info.getInt(), compressed=info.getInt();
            block(b,compressed,len,info.getShort(),data);
        }
        int nodes=info.getInt();
        for(int i=0;i<nodes;i++) {
            long offset=info.getLong(), len=info.getLong();
            int kind=info.getInt();
            String name=zero(info);
            check(offset>=0 && offset<=total && len>=0 && len<=total-offset);
            data.clear(); data.position((int)offset); data.limit((int)(offset+len));
            if ((kind&4)!=0) objects(data.slice(),visitor);
            else if (name.endsWith(".resS")) visitor.read(0,-1,data.slice());
        }
    }
    static void objects(ByteBuffer b, ObjectVisitor visitor) throws IOException {
        check(b.getInt(8)==22 && b.get(16)==0);
        int base=Math.toIntExact(b.getLong(32));
        b.position(48); b.order(ByteOrder.LITTLE_ENDIAN);
        zero(b); b.getInt();
        boolean tree=b.get()!=0;
        int count=b.getInt();
        check(count>0 && count<8192);
        int[] types=new int[count];
        for(int i=0;i<count;i++) {
            types[i]=b.getInt();
            b.position(b.position()+19+(types[i]==114?16:0));
            if (tree) {
                int nodes=b.getInt(), strings=b.getInt();
                check(nodes>=0 && nodes<100000 && strings>=0 && strings<=b.remaining());
                b.position(b.position()+32*nodes+strings);
                int deps=b.getInt();
                check(deps>=0 && deps<=b.remaining()/4);
                b.position(b.position()+4*deps);
            }
        }
        int objects=b.getInt();
        check(objects>=0 && objects<=100000);
        for(int i=0;i<objects;i++) {
            align(b,4); long id=b.getLong();
            long offset=b.getLong();
            int len=b.getInt(), type=b.getInt();
            check(offset>=0 && offset<=b.limit()-base && len>=0 && len<=b.limit()-base-offset && type>=0 && type<count);
            ByteBuffer obj=b.duplicate();
            obj.position(base+(int)offset); obj.limit(obj.position()+len);
            visitor.read(id,types[type],obj.slice().order(ByteOrder.LITTLE_ENDIAN));
        }
    }
    static byte[] field(ByteBuffer b) throws IOException {
        int n=b.getInt();
        check(n>=0 && n<=b.remaining());
        byte[] bytes=new byte[n]; b.get(bytes);
        return bytes;
    }
}
