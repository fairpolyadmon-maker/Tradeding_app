import java.io.*;
import java.util.*;
import java.util.zip.*;

public class ApkPacker {
    public static void main(String[] args) throws Exception {
        File inApk = new File(args[0]);
        File dexFile = new File(args[1]);
        File outApk = new File(args[2]);

        try (ZipFile src = new ZipFile(inApk);
             ZipOutputStream dst = new ZipOutputStream(new BufferedOutputStream(new FileOutputStream(outApk)))) {

            Enumeration<? extends ZipEntry> entries = src.entries();
            while (entries.hasMoreElements()) {
                ZipEntry e = entries.nextElement();
                String name = e.getName().replace('\\', '/');
                if ("classes.dex".equals(name)) continue;

                byte[] data = readAll(src.getInputStream(e));
                String lower = name.toLowerCase(Locale.ROOT);
                boolean store = lower.equals("resources.arsc") || lower.endsWith(".png") || lower.endsWith(".jpg");
                writeEntry(dst, name, data, store);
            }

            byte[] dexBytes = readAll(new FileInputStream(dexFile));
            writeEntry(dst, "classes.dex", dexBytes, false);
        }
    }

    private static void writeEntry(ZipOutputStream dst, String name, byte[] data, boolean store) throws IOException {
        ZipEntry out = new ZipEntry(name);
        if (store) {
            out.setMethod(ZipEntry.STORED);
            out.setSize(data.length);
            out.setCompressedSize(data.length);
            CRC32 crc = new CRC32();
            crc.update(data);
            out.setCrc(crc.getValue());
        } else {
            out.setMethod(ZipEntry.DEFLATED);
        }
        dst.putNextEntry(out);
        dst.write(data);
        dst.closeEntry();
    }

    private static byte[] readAll(InputStream in) throws IOException {
        try (InputStream s = in; ByteArrayOutputStream bos = new ByteArrayOutputStream()) {
            byte[] buf = new byte[16384];
            int n;
            while ((n = s.read(buf)) != -1) bos.write(buf, 0, n);
            return bos.toByteArray();
        }
    }
}
