import java.io.*;
import java.lang.reflect.*;
import java.net.*;
import java.security.*;
import java.security.spec.*;
import java.util.*;
import javax.crypto.*;
import javax.crypto.spec.IvParameterSpec;

/** Minimal loopback protocol client. Uses the tested server's matching packet decoder. */
public final class MidClient
{
    private final String who;
    private final DataInputStream in;
    private final DataOutputStream out;
    private final Method read;
    private final Object[] args;

    private static void write(DataOutputStream out, String s) throws IOException
    {
        out.writeShort(s.length());
        out.writeChars(s);
    }

    private static String text(DataInputStream in) throws IOException
    {
        int n = in.readUnsignedShort();
        StringBuilder sb = new StringBuilder();
        while (n-- > 0)
            sb.append(in.readChar());
        return sb.toString();
    }

    private static byte[] readBytes(DataInputStream in) throws IOException
    {
        byte[] b = new byte[in.readUnsignedShort()];
        in.readFully(b);
        return b;
    }

    private static void sendBytes(DataOutputStream out, byte[] b) throws IOException
    {
        out.writeShort(b.length);
        out.write(b);
    }

    private void report(String s)
    {
        System.out.println(who + " " + s);
    }

    private MidClient(String ns, int port, int protocol, String name) throws Exception
    {
        who = name;
        // Match the native bootstrap order for item metadata in entity packets.
        Class.forName(ns + ".StatisticList");
        Socket socket = new Socket(InetAddress.getByName("127.0.0.1"), port);
        socket.setTcpNoDelay(true);
        socket.setSoTimeout(60000);
        DataInputStream hello = new DataInputStream(socket.getInputStream());
        DataOutputStream login = new DataOutputStream(socket.getOutputStream());
        login.writeByte(2);
        login.writeByte(protocol);
        write(login, name);
        write(login, "127.0.0.1");
        login.writeInt(port);
        login.flush();
        int req = hello.readUnsignedByte();
        if (req == 255)
            throw new IOException(text(hello));
        if (req != 253)
            throw new IOException("Expected server hello: " + req);
        String server = text(hello);
        if (!"-".equals(server))
            throw new IOException("Use only isolated offline test servers");
        PublicKey pub = KeyFactory.getInstance("RSA").generatePublic(new X509EncodedKeySpec(readBytes(hello)));
        byte[] token = readBytes(hello);
        KeyGenerator kg = KeyGenerator.getInstance("AES");
        kg.init(128);
        SecretKey key = kg.generateKey();
        Cipher rsa = Cipher.getInstance("RSA/ECB/PKCS1Padding");
        rsa.init(Cipher.ENCRYPT_MODE, pub);
        login.writeByte(252);
        sendBytes(login, rsa.doFinal(key.getEncoded()));
        sendBytes(login, rsa.doFinal(token));
        login.flush();
        int ack = hello.readUnsignedByte();
        if (ack == 255)
            throw new IOException(text(hello));
        if (ack != 252)
            throw new IOException("Expected server response: " + ack);
        if (readBytes(hello).length != 0 || readBytes(hello).length != 0)
            throw new IOException("Non-empty login acknowledgement");
        IvParameterSpec iv = new IvParameterSpec(key.getEncoded());
        Cipher r = Cipher.getInstance("AES/CFB8/NoPadding");
        r.init(Cipher.DECRYPT_MODE, key, iv);
        Cipher w = Cipher.getInstance("AES/CFB8/NoPadding");
        w.init(Cipher.ENCRYPT_MODE, key, iv);
        in = new DataInputStream(new BufferedInputStream(new CipherInputStream(socket.getInputStream(), r)));
        out = new DataOutputStream(new BufferedOutputStream(new CipherOutputStream(socket.getOutputStream(), w)));
        out.writeByte(205);
        out.writeByte(0);
        out.flush();

        // The decoder gained a socket in 1.4 and a log manager in 1.5.
        Class<?> packet = Class.forName(ns + ".Packet");
        Method decoder = null;
        for (Method method : packet.getMethods())
            if (Modifier.isStatic(method.getModifiers()) && packet.equals(method.getReturnType())
                    && Arrays.asList(method.getParameterTypes()).contains(boolean.class))
                decoder = method;
        if (decoder == null)
            throw new IOException("No packet decoder");
        read = decoder;
        Class<?>[] types = read.getParameterTypes();
        args = new Object[types.length];
        for (int i = 0; i < types.length; i++)
        {
            if (types[i] == boolean.class)
                args[i] = Boolean.FALSE;
            else if (types[i] == Socket.class)
                args[i] = socket;
            else if (types[i].isInstance(in))
                args[i] = in;
        }
    }

    private static double number(Object o, String name) throws Exception
    {
        return ((Number) o.getClass().getField(name).get(o)).doubleValue();
    }

    private synchronized void say(String chat) throws Exception
    {
        out.writeByte(3);
        write(out, chat);
        out.flush();
        report("SENT " + chat);
    }

    private synchronized void close() throws Exception
    {
        out.writeByte(255);
        write(out, "Done testing");
        out.flush();
    }

    private void run() throws Exception
    {
        while (true)
        {
            Object packet = read.invoke(null, args);
            if (packet == null)
                throw new EOFException();
            String id = packet.getClass().getSimpleName();
            synchronized (this)
            {
                if (id.startsWith("Packet0KeepAlive"))
                {
                    out.writeByte(0);
                    out.writeInt((int) number(packet, "a"));
                    out.flush();
                }
                else if (id.equals("Packet1Login"))
                    report("LOGIN");
                else if (id.equals("Packet3Chat"))
                    report("CHAT " + packet.getClass().getField("message").get(packet));
                else if (id.startsWith("Packet255"))
                    throw new IOException("KICK " + packet.getClass().getField("a").get(packet));
                else if (id.startsWith("Packet13"))
                {
                    double x = number(packet, "x"), z = number(packet, "z"),
                           feet = Math.min(number(packet, "stance"), number(packet, "y"));
                    out.writeByte(13);
                    for (double val : new double[] {x, feet, feet + 1.62, z})
                        out.writeDouble(val);
                    out.writeFloat((float) number(packet, "yaw"));
                    out.writeFloat((float) number(packet, "pitch"));
                    out.writeBoolean(true);
                    out.flush();
                    report("POSITION " + x + " " + feet + " " + z);
                }
            }
        }
    }

    public static void main(String[] a) throws Exception
    {
        MidClient player = new MidClient(a[0], Integer.parseInt(a[1]), Integer.parseInt(a[2]), a[3]);
        Thread dispatch = new Thread(() -> {
            try
            {
                player.run();
            }
            catch (Throwable e)
            {
                e.printStackTrace();
                System.exit(11);
            }
        });
        dispatch.setDaemon(true);
        dispatch.start();
        BufferedReader console = new BufferedReader(new InputStreamReader(System.in, "UTF-8"));
        String cmd;
        while ((cmd = console.readLine()) != null)
        {
            if (cmd.equals("STOP"))
                break;
            player.say(cmd);
        }
        player.close();
    }
}
