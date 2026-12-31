package com.everythingmoe.app;

import java.io.File;
import java.io.FileOutputStream;
import java.net.InetAddress;
import java.security.KeyPairGenerator;
import java.security.cert.X509Certificate;

/** Plain-Java tests for the helpers split out of MyFilesActivity. No Android needed. */
public final class TestMain {

    private static int passed = 0;
    private static int failed = 0;

    private TestMain() {
    }

    private static void check(boolean ok, String name) {
        if (ok) {
            passed++;
            System.out.println("ok   " + name);
        } else {
            failed++;
            System.out.println("FAIL " + name);
        }
    }

    public static void main(String[] args) throws Exception {
        check(MyFilesUtil.isInside(new File("/a/b/c"), new File("/a/b")), "isInside child");
        check(!MyFilesUtil.isInside(new File("/a/bc"), new File("/a/b")), "isInside sibling prefix");
        check(MyFilesUtil.isInside(new File("/a/b"), new File("/a/b")), "isInside same path");

        check(MyFilesUtil.isImageName("photo.JPG") && !MyFilesUtil.isImageName("notes.txt"),
                "isImageName");
        check(MyFilesUtil.isDocName("report.pdf") && MyFilesUtil.isDocName("a.CSV")
                && !MyFilesUtil.isDocName("x.mp4"), "isDocName");
        check(MyFilesUtil.isArchiveName("pack.zip", "")
                && MyFilesUtil.isArchiveName("x", "application/x-7z")
                && !MyFilesUtil.isArchiveName("a.txt", "text/plain"), "isArchiveName");

        check(MyFilesUtil.compareBy(2, "b", 0, 0, "a", 0, 0) > 0, "compareBy name");
        check(MyFilesUtil.compareBy(0, "a", 10, 0, "b", 20, 0) < 0, "compareBy date");
        check(MyFilesUtil.compareBy(1, "a", 0, 5, "b", 0, 9) < 0, "compareBy size");
        check(MyFilesUtil.compareBy(3, "a.pdf", 0, 0, "b.txt", 0, 0) < 0, "compareBy type");

        check(Commands.parse("torch on").kind == Commands.Kind.TORCH_ON
                && Commands.parse("turn off the flashlight").kind == Commands.Kind.TORCH_OFF
                && Commands.parse("torch").kind == Commands.Kind.TORCH_TOGGLE, "command torch");
        check(Commands.parse("volume up").kind == Commands.Kind.VOLUME_UP
                && Commands.parse("turn the volume down").kind == Commands.Kind.VOLUME_DOWN
                && Commands.parse("volume 50").kind == Commands.Kind.VOLUME_SET
                && Commands.parse("volume 50").value == 50
                && Commands.parse("mute").kind == Commands.Kind.VOLUME_SET
                && Commands.parse("mute").value == 0, "command volume");
        check(Commands.parse("battery").kind == Commands.Kind.BATTERY, "command battery");
        check(Commands.parse("set a timer for 5 minutes").kind == Commands.Kind.TIMER
                && Commands.parse("set a timer for 5 minutes").value == 300
                && Commands.parse("timer 90 seconds").value == 90
                && Commands.parse("timer 2 hours").value == 7200
                && Commands.parse("timer").kind == Commands.Kind.UNKNOWN, "command timer");
        check(Commands.parse("alarm 7:30").kind == Commands.Kind.ALARM
                && Commands.parse("alarm 7:30").value == 450
                && Commands.parse("set alarm for 7:30 pm").value == 19 * 60 + 30
                && Commands.parse("wake me at 12:05 am").value == 5
                && Commands.parse("alarm 19.45").value == 19 * 60 + 45
                && Commands.parse("alarm noon").kind == Commands.Kind.UNKNOWN, "command alarm");
        check(Commands.parse("open camera").kind == Commands.Kind.OPEN_APP
                && Commands.parse("open the camera").text.equals("camera")
                && Commands.parse("open youtube").text.equals("youtube"), "command open app");
        check(Commands.parse("scan network").kind == Commands.Kind.SCAN
                && Commands.parse("find devices").kind == Commands.Kind.SCAN, "command network scan");
        check(Commands.parse("wake aa:bb:cc:dd:ee:ff").kind == Commands.Kind.WAKE
                && Commands.parse("wake aa:bb:cc:dd:ee:ff").text.equals("aa:bb:cc:dd:ee:ff")
                && Commands.parse("wake on lan aa bb cc dd ee ff").text.equals("aa:bb:cc:dd:ee:ff"),
                "command Wake on LAN");
        check(Commands.parse("help").kind == Commands.Kind.HELP
                && Commands.parse("hello").kind == Commands.Kind.UNKNOWN
                && Commands.parse("  ").kind == Commands.Kind.UNKNOWN, "command help and fallback");
        check("aa:bb:cc:dd:ee:ff".equals(Commands.normalizeMac("AA-BB-CC-DD-EE-FF"))
                && "aa:bb:cc:dd:ee:ff".equals(Commands.normalizeMac("aabbccddeeff"))
                && Commands.normalizeMac("not a mac") == null, "MAC normalisation");

        check(Commands.parse("tap 500 800").kind == Commands.Kind.PILOT_TAP
                && Commands.parse("tap 500 800").value == 500
                && Commands.parse("tap 500 800").value2 == 800
                && Commands.parse("swipe 500 1200 500 400").kind == Commands.Kind.PILOT_SWIPE
                && Commands.parse("swipe 500 1200 500 400").text.equals("500 1200 500 400"),
                "command agent tap and swipe");
        check(Commands.parse("scroll down").kind == Commands.Kind.PILOT_SCROLL
                && Commands.parse("scroll up").text.equals("up")
                && Commands.parse("back").kind == Commands.Kind.PILOT_BACK
                && Commands.parse("home").kind == Commands.Kind.PILOT_HOME
                && Commands.parse("recents").kind == Commands.Kind.PILOT_RECENTS
                && Commands.parse("type hello world").kind == Commands.Kind.PILOT_TYPE
                && Commands.parse("type hello world").text.equals("hello world")
                && Commands.parse("wait 2 seconds").kind == Commands.Kind.PILOT_WAIT
                && Commands.parse("wait 2 seconds").value == 2000,
                "command agent scroll, type and wait");
        check("torch on".equals(Commands.aiCommand("CMD: torch on"))
                && "volume 50".equals(Commands.aiCommand("Sure.\ncmd: volume 50"))
                && Commands.aiCommand("Torch on.") == null
                && Commands.aiCommand("CMD:  ") == null
                && Commands.aiCommand(null) == null, "AI reply CMD line");

        check("0 GB".equals(MyFilesUtil.usedSize(0)), "usedSize zero");
        check("1.5 GB".equals(MyFilesUtil.usedSize(1500000000L)), "usedSize GB");
        check(MyFilesUtil.nominalBytes(64000000000L) == 64000000000L, "nominalBytes 64 GB");
        check("64 GB".equals(MyFilesUtil.totalSize(64000000000L)), "totalSize 64 GB");
        check(MyFilesUtil.effectiveTotal(64000000000L, 64000000000L) == 64000000000L,
                "effectiveTotal full size");
        check(MyFilesUtil.effectiveTotal(31000000000L, 32000000000L) == 31000000000L,
                "effectiveTotal small card");
        check("No storage found".equals(MyFilesUtil.freeLine(0, 0)), "freeLine no storage");
        check(MyFilesUtil.freeLine(32000000000L, 64000000000L).endsWith("free of 64 GB"),
                "freeLine text");
        check("Today".equals(MyFilesUtil.dayGroup(System.currentTimeMillis())), "dayGroup today");
        check(MyFilesUtil.monthDay(0).isEmpty()
                && !MyFilesUtil.monthDay(System.currentTimeMillis()).isEmpty(), "monthDay");

        check("YWJj".equals(RequireDigest.base64("abc".getBytes("UTF-8"))), "base64 encodes abc");
        String sha256 = "ungWv48Bz+pBQUDeXa4iI7ADYaOWF3qctBD/YfIAFa0=";
        String sha384 = "ywB1P0WjXou1oD1pmsZQBycsMqsO3tFjGotgWkP/W+2AhgcroefMI1i67KE0yCWn";
        String sha512 = "3a81oZNherrMQXNJriBBMRLm+k6JqX6iCp7u5ktV05ohkpkqJ0/BqDa6PCOj/uu9RU1EI2Q86A4qmslPpUyknw==";
        check(RequireDigest.verify("https://x.test/a.js#sha256-" + sha256, "abc"),
                "verify accepts a sha256 pin");
        check(RequireDigest.verify("https://x.test/a.js#sha384-" + sha384, "abc"),
                "verify accepts a sha384 pin");
        check(RequireDigest.verify("https://x.test/a.js#sha512-" + sha512, "abc"),
                "verify accepts a sha512 pin");
        check(!RequireDigest.verify("https://x.test/a.js#sha256-" + sha256, "abd"),
                "verify rejects a wrong digest");
        check(!RequireDigest.verify("https://x.test/a.js", "abc"),
                "verify rejects a missing pin");
        check(!RequireDigest.verify("https://x.test/a.js#md5-abc", "abc"),
                "verify rejects an unknown algorithm");
        check(RequireDigest.verify("https://x.test/a.js#sha256-"
                        + sha256.replace("+", "%2B").replace("=", "%3D"), "abc"),
                "verify accepts a URL-encoded digest");

        check(UpdateNotes.clean(null).length() == 0, "clean handles null notes");
        check(UpdateNotes.clean("  a  \r\n\r\n  b <!-- hidden -->\n").equals("a\nb"),
                "clean tidies lines and drops comments");
        StringBuilder longNotes = new StringBuilder();
        for (int i = 0; i < 200; i++) {
            longNotes.append("line ").append(i).append('\n');
        }
        String capped = UpdateNotes.clean(longNotes.toString());
        check(capped.length() <= UpdateNotes.MAX_CHARS + 3 && capped.endsWith("\u2026"),
                "clean caps long notes");
        check(UpdateNotes.sameVersion("v1.184", "1.184") && !UpdateNotes.sameVersion("1.184", "1.183"),
                "sameVersion compares the tag with versionName");
        check(!UpdateNotes.sameVersion("", "") && !UpdateNotes.sameVersion("v", ""),
                "sameVersion rejects an empty version");

        check(CsvTable.isTable("rates.csv") && CsvTable.isTable("data.TSV")
                && !CsvTable.isTable("notes.txt") && CsvTable.delimiter("a.csv") == ','
                && CsvTable.delimiter("a.tsv") == '\t', "CsvTable spots CSV and TSV files");
        java.util.List<java.util.List<String>> csv =
                CsvTable.parse("name,note\r\nAnn,\"a, b\"\r\nBob,\"say \"\"hi\"\"\"\r\n", ',');
        check(csv.size() == 3 && csv.get(0).size() == 2 && "Ann".equals(csv.get(1).get(0))
                && "a, b".equals(csv.get(1).get(1)) && "say \"hi\"".equals(csv.get(2).get(1)),
                "CsvTable parses quoted fields and CRLF");
        java.util.List<java.util.List<String>> tsv =
                CsvTable.parse("a\tb\n\"line1\nline2\"\tc\n", '\t');
        check(tsv.size() == 2 && "line1\nline2".equals(tsv.get(1).get(0))
                && "c".equals(tsv.get(1).get(1)), "CsvTable keeps tabs and quoted newlines");
        check(CsvTable.join(CsvTable.parse("a,b\n1,\"x,y\"\n", ','), ',').equals("a,b\n1,\"x,y\""),
                "CsvTable joins with quotes only where needed");
        check(CsvTable.parse("", ',').isEmpty() && CsvTable.join(new java.util.ArrayList<java.util.List<String>>(), ',').isEmpty(),
                "CsvTable handles an empty file");

        check(NetGuard.blockedHost("localhost") && NetGuard.blockedHost("printer.local")
                && NetGuard.blockedHost("router") && NetGuard.blockedHost("metadata.google.internal")
                && !NetGuard.blockedHost("example.com") && !NetGuard.blockedHost("8.8.8.8"),
                "NetGuard blocks local names and keeps public names");
        check(NetGuard.publicAddress(InetAddress.getByName("8.8.8.8"))
                && !NetGuard.publicAddress(InetAddress.getByName("127.0.0.1"))
                && !NetGuard.publicAddress(InetAddress.getByName("10.1.2.3"))
                && !NetGuard.publicAddress(InetAddress.getByName("172.16.4.5"))
                && !NetGuard.publicAddress(InetAddress.getByName("192.168.1.9"))
                && !NetGuard.publicAddress(InetAddress.getByName("169.254.1.2"))
                && !NetGuard.publicAddress(InetAddress.getByName("100.64.0.1"))
                && !NetGuard.publicAddress(InetAddress.getByName("224.0.0.1"))
                && !NetGuard.publicAddress(InetAddress.getByName("fc00::1"))
                && !NetGuard.publicAddress(InetAddress.getByName("fe80::1"))
                && NetGuard.publicAddress(InetAddress.getByName("2001:4860:4860::8888")),
                "NetGuard blocks private, local and multicast addresses");
        check(NetGuard.publicUrl("https://8.8.8.8/a")
                && !NetGuard.publicUrl("http://127.0.0.1/")
                && !NetGuard.publicUrl("http://192.168.1.1/")
                && !NetGuard.publicUrl("http://[::1]/")
                && !NetGuard.publicUrl("file:///etc/hosts")
                && !NetGuard.publicUrl("https://user@8.8.8.8/"),
                "NetGuard checks scheme, address and embedded user info");

        byte[] salt = "salt".getBytes("UTF-8");
        check("120fb6cffcf8b32c43e7225256c4f837a86548c92ccc35480805987cb70be17b".equals(
                hex(Kdf.derive("password", salt, Kdf.SHA256, 1, 256))),
                "Kdf matches the PBKDF2-HMAC-SHA256 vector");
        check("0c60c80f961f0e71f3a9b524af6012062fe037a6".equals(
                hex(Kdf.derive("password", salt, Kdf.SHA1, 1, 160))),
                "Kdf matches the PBKDF2-HMAC-SHA1 vector");
        check("120fb6cffcf8b32c43e7225256c4f837a86548c92ccc35480805987cb70be17b".equals(
                hex(Kdf.manual("password", salt, 1, 256, Kdf.SHA256))),
                "Kdf manual fallback matches the SHA-256 vector");
        check(Kdf.lockRounds(Kdf.SHA256) > Kdf.lockRounds(Kdf.SHA1)
                && Kdf.backupRounds(Kdf.SHA256) > Kdf.backupRounds(Kdf.SHA1)
                && (Kdf.preferred() == Kdf.SHA256 || Kdf.preferred() == Kdf.SHA1),
                "Kdf uses stronger rounds and a supported scheme");

        byte[] plain = "{\"app\":\"EverythingMoe\"}".getBytes("UTF-8");
        byte[] current = BackupEnvelope.sealWith(plain, "secret pass", Kdf.SHA256);
        check(current[3] == '2' && java.util.Arrays.equals(plain,
                BackupEnvelope.open(current, "secret pass")),
                "BackupEnvelope seals and opens the SHA-256 format");
        byte[] legacy = BackupEnvelope.sealWith(plain, "secret pass", Kdf.SHA1);
        check(legacy[3] == '1' && java.util.Arrays.equals(plain,
                BackupEnvelope.open(legacy, "secret pass")),
                "BackupEnvelope still opens the old SHA-1 format");
        boolean rejected = false;
        try {
            BackupEnvelope.open(legacy, "wrong pass");
        } catch (Exception bad) {
            rejected = true;
        }
        check(rejected, "BackupEnvelope rejects a wrong passphrase");

        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        java.security.KeyPair keys = generator.generateKeyPair();
        X509Certificate cert = SessionCert.certificate("192.168.0.179", keys);
        cert.checkValidity();
        cert.verify(keys.getPublic());
        boolean san = false;
        java.util.Collection<java.util.List<?>> names = cert.getSubjectAlternativeNames();
        if (names != null) {
            for (java.util.List<?> entry : names) {
                if (entry.size() > 1 && Integer.valueOf(7).equals(entry.get(0))
                        && "192.168.0.179".equals(entry.get(1))) {
                    san = true;
                }
            }
        }
        check(san && cert.getSubjectX500Principal().getName().contains("EverythingMoe"),
                "SessionCert signs a certificate with the Wi-Fi IP");
        check(SessionCert.context("192.168.0.179") != null,
                "SessionCert builds a TLS context");

        java.util.List<String> none = new java.util.ArrayList<String>();
        check(ConnectRules.allows("https://example.com/page", "https://example.com/api", none)
                && ConnectRules.allows("https://www.example.com/page", "https://example.com/api", none)
                && !ConnectRules.allows("https://example.com/page", "https://other.test/api", none)
                && ConnectRules.allows("https://example.com/page",
                        "https://cdn.example.com/a", java.util.Arrays.asList("*.example.com"))
                && ConnectRules.allows("https://example.com/page",
                        "https://api.other.test/a", java.util.Arrays.asList("api.*.test"))
                && ConnectRules.allows("https://example.com/page",
                        "https://example.com/x", java.util.Arrays.asList("self"))
                && !ConnectRules.allows("https://example.com/page",
                        "https://example.com.evil.test/x", java.util.Arrays.asList("example.com"))
                && ConnectRules.allows("https://example.com/page",
                        "https://any.test/x", java.util.Arrays.asList("*"))
                && !ConnectRules.allows("about:blank", "https://example.com/x", none),
                "ConnectRules follows @connect hosts, wildcards, self and same-host default");
        check(NetGuard.resolve("https://8.8.8.8/x") != null
                && NetGuard.resolve("https://8.8.8.8/x").host.equals("8.8.8.8")
                && NetGuard.resolve("https://8.8.8.8/x").port == 443
                && NetGuard.resolve("https://8.8.8.8/x").https
                && NetGuard.resolve("http://127.0.0.1/") == null
                && NetGuard.resolve("http://localhost/") == null
                && NetGuard.resolve("file:///etc/hosts") == null,
                "NetGuard.resolve returns a pinned public target and rejects local URLs");

        byte[] aesExtra = new byte[]{0x01, (byte) 0x99, 0x07, 0x00, 0x01, 0x00,
                0x41, 0x45, 0x03, 0x08, 0x00};
        ZipAes.Spec spec = ZipAes.parseExtra(aesExtra);
        check(spec != null && spec.strength == 3 && spec.method == 8
                && spec.keyLength == 32 && spec.saltLength == 16,
                "ZipAes reads the WinZip AES extra field");
        check(ZipAes.parseExtra(new byte[]{0x55, 0x54, 0x01, 0x00, 0x00}) == null,
                "ZipAes ignores other extra fields");
        byte[] aesSalt = "0123456789abcdef".getBytes("UTF-8");
        byte[] stored = "hello AES zip".getBytes("UTF-8");
        byte[] storedRaw = winZipAes(stored, false, "pw", aesSalt);
        ZipAes.Spec storeSpec = new ZipAes.Spec(3, 0);
        byte[] readStore = readAll(ZipAes.open(
                new java.io.ByteArrayInputStream(storedRaw), "pw", storeSpec));
        check(java.util.Arrays.equals(stored, readStore),
                "ZipAes decrypts a stored WinZip AES stream");
        byte[] deflated = deflate(stored);
        byte[] deflatedRaw = winZipAes(deflated, false, "pw", aesSalt);
        byte[] readDeflated = readAll(ZipAes.open(
                new java.io.ByteArrayInputStream(deflatedRaw), "pw", new ZipAes.Spec(3, 8)));
        check(java.util.Arrays.equals(stored, readDeflated),
                "ZipAes decrypts and inflates a deflated WinZip AES stream");
        boolean aesWrong = false;
        try {
            readAll(ZipAes.open(new java.io.ByteArrayInputStream(storedRaw), "bad", storeSpec));
        } catch (ZipAes.PasswordException bad) {
            aesWrong = true;
        }
        check(aesWrong, "ZipAes rejects a wrong password before decrypting");
        byte[] tampered = storedRaw.clone();
        tampered[tampered.length - 1] ^= 1;
        boolean aesTampered = false;
        try {
            readAll(ZipAes.open(new java.io.ByteArrayInputStream(tampered), "pw", storeSpec));
        } catch (java.io.IOException bad) {
            aesTampered = true;
        }
        check(aesTampered, "ZipAes rejects a bad authentication code");

        File dir = new File(System.getProperty("java.io.tmpdir"), "em-test-" + System.nanoTime());
        dir.mkdirs();
        File existing = new File(dir, "note.txt");
        FileOutputStream out = new FileOutputStream(existing);
        out.write(1);
        out.close();
        check("note (1).txt".equals(MyFilesUtil.uniqueTarget(dir, "note.txt").getName()),
                "uniqueTarget adds (1)");
        check("fresh.txt".equals(MyFilesUtil.uniqueTarget(dir, "fresh.txt").getName()),
                "uniqueTarget keeps a free name");
        check("b_bad_name.txt".equals(MyFilesUtil.uniqueTarget(dir, "a/b:bad?name.txt").getName()),
                "uniqueTarget sanitises the name");
        check("c_.txt".equals(CallUtil.safeName("a/b/c?.txt", "file")), "call safeName keeps base");
        check("hidden".equals(CallUtil.safeName("..hidden", "file")), "call safeName drops leading dots");
        check("fallback".equals(CallUtil.safeName("   ", "fallback")), "call safeName fallback");
        check("ABcd-123".equals(CallUtil.safeId("AB:cd-12_3")), "call safeId filters id");
        check("CCDD".equals(CallUtil.shortId("aa:bb:cc:dd")), "call shortId last four");
        check("12".equals(CallUtil.voiceSeconds("voice_12_0123_999.m4a")), "call voiceSeconds");
        check("0123".equals(CallUtil.voiceAmps("voice_12_0123_999.m4a")), "call voiceAmps");
        check("fresh.jpg".equals(CallUtil.unique(dir, "fresh.jpg").getName()), "call unique free name");
        check("note-2.txt".equals(CallUtil.unique(dir, "note.txt").getName()), "call unique adds -2");

        // v1.212: PC link QR decode and parse, Gemma helpers.
        String qrText = "{\"endpoint\":\"http://192.168.0.5:8080/v1\",\"code\":\"123456\"}";
        com.google.zxing.common.BitMatrix matrix = new com.google.zxing.qrcode.QRCodeWriter()
                .encode(qrText, com.google.zxing.BarcodeFormat.QR_CODE, 1, 1);
        int modules = matrix.getWidth();
        int scale = 8;
        int qrSize = modules * scale;
        int[] qrPixels = new int[qrSize * qrSize];
        byte[] qrYuv = new byte[qrSize * qrSize];
        for (int qy = 0; qy < qrSize; qy++) {
            for (int qx = 0; qx < qrSize; qx++) {
                boolean dark = matrix.get(qx / scale, qy / scale);
                qrPixels[qy * qrSize + qx] = dark ? 0xFF000000 : 0xFFFFFFFF;
                qrYuv[qy * qrSize + qx] = (byte) (dark ? 0 : 255);
            }
        }
        check(qrText.equals(PcLink.decodeRgb(qrPixels, qrSize, qrSize)), "QR decode from an image");
        check(qrText.equals(PcLink.decodeYuv(qrYuv, qrSize, qrSize)), "QR decode from camera luma");
        PcLink.Link fromJson = PcLink.parse(qrText);
        check(fromJson != null && "http://192.168.0.5:8080/v1".equals(fromJson.host)
                && "123456".equals(fromJson.code), "PC link from JSON");
        PcLink.Link fromUrl = PcLink.parse("http://192.168.0.9:9000?code=abcd");
        check(fromUrl != null && "http://192.168.0.9:9000/v1".equals(fromUrl.host)
                && "abcd".equals(fromUrl.code), "PC link from a URL adds /v1 and reads the code");
        PcLink.Link fromQuery = PcLink.parse(
                "ultron://pair?endpoint=http%3A%2F%2F10.0.0.2%3A7000%2Fv1&code=PAIR42");
        check(fromQuery != null && "http://10.0.0.2:7000/v1".equals(fromQuery.host)
                && "PAIR42".equals(fromQuery.code), "PC link from query parameters");
        check(PcLink.parse("hello world") == null, "PC link needs an address");
        check(Gemma.fits(1024L * 1024 * 1024, 806058496L)
                && !Gemma.fits(900L * 1024 * 1024, 806058496L), "Gemma space check keeps a buffer");
        check("llama-server -m \"/x/y.gguf\" --jinja --reasoning off --host 127.0.0.1 --port 8081"
                .equals(Gemma.serverCommand("/x/y.gguf", 8081)), "LFM3 server command uses jinja and no reasoning");
        check("8081".equals(String.valueOf(Gemma.portOf("http://127.0.0.1:8081/v1")))
                && "http://127.0.0.1:8081/v1/models".equals(Gemma.modelsUrl("http://127.0.0.1:8081/v1")),
                "Gemma endpoint helpers");
        check("LFM3-Omni-2B-Abliter8-Q6_K.gguf".equals(Gemma.fileName(Gemma.MODELS[0].url)),
                "LFM3 model file name");
        check(Gemma.serverCommand("/x/y.gguf", "/x/mmproj.gguf", 8081)
                .contains("--mmproj \"/x/mmproj.gguf\" --jinja --reasoning off"), "LFM3 command loads the image input");
        check(Gemma.isMmprojName("mmproj-LFM3-Omni-2B-F16.gguf")
                && Gemma.isMmprojName("MMPROJ-LFM3-Omni-2B-Abliter8-BF16.GGUF")
                && !Gemma.isMmprojName("LFM3-Omni-2B-Abliter8-Q6_K.gguf"),
                "mmproj file names are told apart from model files");
        java.io.File mmDir = new java.io.File(dir, "mmproj");
        mmDir.mkdirs();
        check("".equals(Gemma.findMmproj(mmDir)), "mmproj search finds nothing in an empty folder");
        java.io.File other = new java.io.File(mmDir, "mmproj-LFM3-Omni-2B-F16.gguf");
        other.createNewFile();
        check(other.getAbsolutePath().equals(Gemma.findMmproj(mmDir)), "mmproj search accepts the AtomicChat file name");
        java.io.File own = new java.io.File(mmDir, Gemma.MMPROJ_NAME);
        own.createNewFile();
        check(own.getAbsolutePath().equals(Gemma.findMmproj(mmDir)), "mmproj search prefers the app's own file");
        own.delete();
        other.delete();
        mmDir.delete();
        existing.delete();
        dir.delete();

        System.out.println(passed + " passed, " + failed + " failed");
        if (failed > 0) {
            System.exit(1);
        }
    }

    private static byte[] winZipAes(byte[] data, boolean unused, String password, byte[] salt)
            throws Exception {
        int keyLength = 32;
        byte[] material = Kdf.derive(password, salt, Kdf.SHA1, 1000,
                (keyLength * 2 + 2) * 8);
        byte[] encKey = java.util.Arrays.copyOfRange(material, 0, keyLength);
        byte[] authKey = java.util.Arrays.copyOfRange(material, keyLength,
                keyLength * 2);
        javax.crypto.Cipher cipher = javax.crypto.Cipher.getInstance("AES/ECB/NoPadding");
        cipher.init(javax.crypto.Cipher.ENCRYPT_MODE,
                new javax.crypto.spec.SecretKeySpec(encKey, "AES"));
        byte[] counter = new byte[16];
        counter[0] = 1;
        byte[] stream = new byte[16];
        int streamAt = 16;
        byte[] out = new byte[data.length];
        for (int i = 0; i < data.length; i++) {
            if (streamAt == 16) {
                byte[] block = cipher.doFinal(counter);
                System.arraycopy(block, 0, stream, 0, 16);
                streamAt = 0;
                for (int c = 0; c < 16; c++) {
                    counter[c] = (byte) (counter[c] + 1);
                    if (counter[c] != 0) {
                        break;
                    }
                }
            }
            out[i] = (byte) (data[i] ^ stream[streamAt++]);
        }
        javax.crypto.Mac mac = javax.crypto.Mac.getInstance("HmacSHA1");
        mac.init(new javax.crypto.spec.SecretKeySpec(authKey, "HmacSHA1"));
        byte[] tag = mac.doFinal(out);
        java.io.ByteArrayOutputStream raw = new java.io.ByteArrayOutputStream();
        raw.write(salt);
        raw.write(material[keyLength * 2] & 0xFF);
        raw.write(material[keyLength * 2 + 1] & 0xFF);
        raw.write(out);
        raw.write(tag, 0, 10);
        return raw.toByteArray();
    }

    private static byte[] deflate(byte[] data) {
        java.util.zip.Deflater deflater = new java.util.zip.Deflater(
                java.util.zip.Deflater.DEFAULT_COMPRESSION, true);
        deflater.setInput(data);
        deflater.finish();
        byte[] buf = new byte[256];
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        while (!deflater.finished()) {
            int got = deflater.deflate(buf);
            out.write(buf, 0, got);
        }
        deflater.end();
        return out.toByteArray();
    }

    private static byte[] readAll(java.io.InputStream in) throws java.io.IOException {
        try {
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[1024];
            int got;
            while ((got = in.read(buf)) >= 0) {
                out.write(buf, 0, got);
            }
            return out.toByteArray();
        } finally {
            in.close();
        }
    }

    private static String hex(byte[] data) {
        StringBuilder out = new StringBuilder();
        for (byte b : data) {
            out.append(String.format("%02x", b & 0xFF));
        }
        return out.toString();
    }
}
