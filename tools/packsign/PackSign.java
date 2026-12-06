// Emergence Native - signatures for game packs and the update index. GPL-3.0-only.
//
// Run with the JDK's single-file launcher (no build step):
//   java PackSign.java keygen <private.pem> <public.pem>     new EC P-256 key pair (refuses to overwrite)
//   java PackSign.java sign   <private.pem> <file>           writes <file>.sig
//   java PackSign.java verify <public.pem>  <file>           checks <file>.sig, exit code 0 when good
//
// The signature is SHA256withECDSA over the whole file, in the DER form java.security.Signature
// produces and accepts; the Emergence app verifies it the same way with the public key built
// into it. Keys are PEM: PKCS#8 for the private key, X.509 SubjectPublicKeyInfo for the public.

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Signature;
import java.security.spec.ECGenParameterSpec;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;

public class PackSign {
    static byte[] pem(Path file) throws Exception {
        StringBuilder body = new StringBuilder();
        for (String line : Files.readAllLines(file, StandardCharsets.US_ASCII)) {
            if (!line.startsWith("-----")) {
                body.append(line.trim());
            }
        }
        return Base64.getDecoder().decode(body.toString());
    }

    static void writePem(Path file, String label, byte[] der) throws Exception {
        String text = "-----BEGIN " + label + "-----\n"
            + Base64.getMimeEncoder(64, new byte[] {'\n'}).encodeToString(der)
            + "\n-----END " + label + "-----\n";
        Files.write(file, text.getBytes(StandardCharsets.US_ASCII));
    }

    static void update(Signature signature, Path file) throws Exception {
        try (java.io.InputStream in = Files.newInputStream(file)) {
            byte[] buffer = new byte[1 << 16];
            for (int n; (n = in.read(buffer)) > 0; ) {
                signature.update(buffer, 0, n);
            }
        }
    }

    public static void main(String[] args) throws Exception {
        if (args.length != 3) {
            System.err.println("usage: keygen <private.pem> <public.pem> | sign <private.pem> <file> | verify <public.pem> <file>");
            System.exit(2);
        }
        Path first = Paths.get(args[1]);
        Path second = Paths.get(args[2]);
        switch (args[0]) {
            case "keygen": {
                if (Files.exists(first) || Files.exists(second)) {
                    System.err.println("a key file already exists there; not overwriting");
                    System.exit(1);
                }
                KeyPairGenerator generator = KeyPairGenerator.getInstance("EC");
                generator.initialize(new ECGenParameterSpec("secp256r1"));
                KeyPair pair = generator.generateKeyPair();
                writePem(first, "PRIVATE KEY", pair.getPrivate().getEncoded());
                writePem(second, "PUBLIC KEY", pair.getPublic().getEncoded());
                System.out.println("key pair written");
                break;
            }
            case "sign": {
                Signature signature = Signature.getInstance("SHA256withECDSA");
                signature.initSign(KeyFactory.getInstance("EC").generatePrivate(new PKCS8EncodedKeySpec(pem(first))));
                update(signature, second);
                Files.write(Paths.get(args[2] + ".sig"), signature.sign());
                break;
            }
            case "verify": {
                Signature signature = Signature.getInstance("SHA256withECDSA");
                signature.initVerify(KeyFactory.getInstance("EC").generatePublic(new X509EncodedKeySpec(pem(first))));
                update(signature, second);
                boolean good = signature.verify(Files.readAllBytes(Paths.get(args[2] + ".sig")));
                System.out.println(good ? "good signature" : "BAD signature");
                System.exit(good ? 0 : 1);
                break;
            }
            default:
                System.err.println("unknown command " + args[0]);
                System.exit(2);
        }
    }
}
