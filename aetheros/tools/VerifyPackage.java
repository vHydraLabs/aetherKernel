// Checks an OTA zip the way Android's updater does before installing it:
// a port of android.os.RecoverySystem.verifyPackage() (AOSP, Apache 2.0) to the
// JDK, using the same sun.security.pkcs.PKCS7 parser.
//
//   java -Xmx3g --add-exports java.base/sun.security.pkcs=ALL-UNNAMED \
//        aetheros/tools/VerifyPackage.java <ota.zip> <otacerts.zip>
//
// Exit 0 and "verified" only if the footer, the end-of-central-directory
// record, the PKCS#7 signature and the signer (one of otacerts.zip's
// certificates) all check out.
import java.io.*;
import java.security.PublicKey;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.util.*;
import java.util.zip.*;
import sun.security.pkcs.PKCS7;
import sun.security.pkcs.SignerInfo;

public class VerifyPackage {
    static Set<X509Certificate> trusted(File otacerts) throws Exception {
        Set<X509Certificate> out = new HashSet<>();
        CertificateFactory cf = CertificateFactory.getInstance("X.509");
        try (ZipFile zip = new ZipFile(otacerts)) {
            for (Enumeration<? extends ZipEntry> e = zip.entries(); e.hasMoreElements(); ) {
                try (InputStream is = zip.getInputStream(e.nextElement())) {
                    out.add((X509Certificate) cf.generateCertificate(is));
                }
            }
        }
        return out;
    }

    public static void main(String[] args) throws Exception {
        File pkg = new File(args[0]);
        try (RandomAccessFile raf = new RandomAccessFile(pkg, "r")) {
            final long fileLen = raf.length();
            raf.seek(fileLen - 6);
            byte[] footer = new byte[6];
            raf.readFully(footer);
            if (footer[2] != (byte) 0xff || footer[3] != (byte) 0xff) {
                throw new SignatureException("no signature in file (no footer)");
            }
            final int commentSize = (footer[4] & 0xff) | ((footer[5] & 0xff) << 8);
            final int signatureStart = (footer[0] & 0xff) | ((footer[1] & 0xff) << 8);
            byte[] eocd = new byte[commentSize + 22];
            raf.seek(fileLen - (commentSize + 22));
            raf.readFully(eocd);
            if (eocd[0] != (byte) 0x50 || eocd[1] != (byte) 0x4b || eocd[2] != (byte) 0x05 || eocd[3] != (byte) 0x06) {
                throw new SignatureException("no signature in file (bad footer)");
            }
            for (int i = 4; i < eocd.length - 3; ++i) {
                if (eocd[i] == (byte) 0x50 && eocd[i + 1] == (byte) 0x4b && eocd[i + 2] == (byte) 0x05 && eocd[i + 3] == (byte) 0x06) {
                    throw new SignatureException("EOCD marker found after start of EOCD");
                }
            }
            PKCS7 block = new PKCS7(new ByteArrayInputStream(eocd, commentSize + 22 - signatureStart, signatureStart));
            X509Certificate[] certificates = block.getCertificates();
            if (certificates == null || certificates.length == 0) {
                throw new SignatureException("signature contains no certificates");
            }
            PublicKey signatureKey = certificates[0].getPublicKey();
            SignerInfo[] signerInfos = block.getSignerInfos();
            if (signerInfos == null || signerInfos.length == 0) {
                throw new SignatureException("signature contains no signedData");
            }
            SignerInfo signerInfo = signerInfos[0];
            boolean verified = false;
            for (X509Certificate c : trusted(new File(args[1]))) {
                if (c.getPublicKey().equals(signatureKey)) { verified = true; break; }
            }
            if (!verified) {
                throw new SignatureException("signature doesn't match any trusted key");
            }
            // Android's PKCS7.verify() streams the data; the JDK's takes a byte[] (hence -Xmx).
            byte[] signed = new byte[(int) (fileLen - commentSize - 2)];
            raf.seek(0);
            raf.readFully(signed);
            SignerInfo verifyResult = block.verify(signerInfo, signed);
            if (verifyResult == null) {
                throw new SignatureException("signature digest verification failed");
            }
        }
        System.out.println(pkg.getName() + ": verified");
    }

    static class SignatureException extends Exception {
        SignatureException(String m) { super(m); }
    }
}
