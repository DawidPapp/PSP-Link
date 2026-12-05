package pl.psplink;

import java.io.*;
import java.util.zip.CRC32;

/** Raw ISO staging, bounded RAM. CRC checks transfer integrity, not provenance. */
public final class IsoImage {
    public static final long LIMIT = 2147481600L; // 2 GiB minus one sector; signed file APIs
    public interface Progress { void update(long bytes); }
    public static boolean validName(String name) {
        return name != null && name.matches("[A-Za-z0-9_-]{1,40}");
    }
    public static boolean validSize(long size) {
        return size >= 18*2048 && size <= LIMIT && size%2048 == 0;
    }
    public static boolean primaryVolume(byte[] prefix, int count) {
        for(int p=16*2048;p+7<=count && p<32*2048;p+=2048)
            if(prefix[p]==1 && prefix[p+1]=='C' && prefix[p+2]=='D' && prefix[p+3]=='0' &&
               prefix[p+4]=='0' && prefix[p+5]=='1' && prefix[p+6]==1) return true;
        return false;
    }
    public static long prepare(InputStream source, File target, Progress progress) throws IOException {
        try {
            CRC32 crc=new CRC32();long count=0;
            byte[] buffer=new byte[32768], prefix=new byte[65536];int saved=0;
            try(OutputStream out=new BufferedOutputStream(new FileOutputStream(target))) {
                for(int n;(n=source.read(buffer))!=-1;) {
                    if(Thread.currentThread().isInterrupted()) throw new IOException("Anulowano.");
                    count+=n;
                    if(count>LIMIT) throw new IOException("ISO przekracza limit 2 GiB minus 2 KiB.");
                    int take=Math.min(n,prefix.length-saved);
                    System.arraycopy(buffer,0,prefix,saved,take);saved+=take;
                    if(saved==prefix.length && !primaryVolume(prefix,saved))
                        throw new IOException("Wybierz surowy plik ISO (nie ZIP ani CSO).");
                    crc.update(buffer,0,n);out.write(buffer,0,n);
                    if(progress!=null) progress.update(count);
                }
            }
            if(!validSize(count) || !primaryVolume(prefix,saved))
                throw new IOException("Niepoprawny rozmiar lub nagłówek ISO.");
            return crc.getValue();
        } catch(IOException e) { target.delete();throw e; }
    }
}
