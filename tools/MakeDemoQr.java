import com.google.zxing.*;
import com.google.zxing.qrcode.QRCodeWriter;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.Map;
import javax.imageio.ImageIO;

/** Regenerates docs/demo-qr.png: java -cp zxing-core.jar tools/MakeDemoQr.java docs/demo-qr.png "omnipay://pay?..." */
public class MakeDemoQr {
    public static void main(String[] a) throws Exception {
        var m = new QRCodeWriter().encode(a[1], BarcodeFormat.QR_CODE, 720, 720, Map.of(EncodeHintType.MARGIN, 3));
        var img = new BufferedImage(720, 720, BufferedImage.TYPE_INT_RGB);
        for (int x = 0; x < 720; x++) for (int y = 0; y < 720; y++) img.setRGB(x, y, m.get(x, y) ? 0 : 0xFFFFFF);
        ImageIO.write(img, "png", new File(a[0]));
    }
}
