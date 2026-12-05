import pl.psplink.IsoImage;
import java.io.*;
import java.nio.file.*;
import java.util.zip.CRC32;

public final class IsoImageTest {
    static void check(boolean v) {if(!v)throw new AssertionError();}
    static void reject(byte[] data,File out)throws Exception {
        boolean failed=false;
        try {IsoImage.prepare(new ByteArrayInputStream(data),out,null);}catch(IOException expected){failed=true;}
        check(failed && !out.exists());
    }
    public static void main(String[] args)throws Exception {
        File fixture=new File(args[0]),out=new File(args[1]);
        long crc;
        try(InputStream in=new FileInputStream(fixture)){crc=IsoImage.prepare(in,out,null);}
        check(out.length()==fixture.length());
        CRC32 check=new CRC32();byte[] b=new byte[32768];
        try(InputStream in=new FileInputStream(out)) {for(int n;(n=in.read(b))!=-1;)check.update(b,0,n);}
        check(check.getValue()==crc);
        check(IsoImage.validSize(IsoImage.LIMIT));
        for(long n:new long[]{-1,0,32768,36865,IsoImage.LIMIT+1,2147483648L,4294967296L})check(!IsoImage.validSize(n));
        for(String name:new String[]{"../escape","a.iso","a/b","a\\b","", "x y"})check(!IsoImage.validName(name));
        check(IsoImage.validName("My_Game-1"));
        reject(new byte[65536],out);
        byte[] prefix=Files.readAllBytes(Paths.get(args[2]));
        check(IsoImage.primaryVolume(prefix,prefix.length));
        byte[] shifted=new byte[65536];System.arraycopy(prefix,32768,shifted,34816,2048);
        check(IsoImage.primaryVolume(shifted,shifted.length));
        reject(java.util.Arrays.copyOf(prefix,65535),out);
        Thread.currentThread().interrupt();
        reject(prefix,out);Thread.interrupted();
        System.out.println("PASS: ISO bounded staging, CRC, size boundaries, descriptor scan, names, invalid images, interrupted staging cleanup.");
    }
}
