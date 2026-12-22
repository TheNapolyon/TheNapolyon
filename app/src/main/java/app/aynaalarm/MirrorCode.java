package app.aynaalarm;

import com.google.zxing.BinaryBitmap;
import com.google.zxing.DecodeHintType;
import com.google.zxing.PlanarYUVLuminanceSource;
import com.google.zxing.ReaderException;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.qrcode.QRCodeReader;
import java.util.Collections;

/** Gri kareden aynalanmış QR okur. Uzaktaki küçük kod için ortayı 2 kat büyüterek, yakındaki için küçülterek de dener. */
final class MirrorCode {
    static String read(byte[] d, int stride, int w, int h, int pass) {
        if (pass == 0) return decode(d, stride, h, w, h);
        if (pass == 2) return half(d, stride, w, h);
        int cw = w * 6 / 10, ch = h * 7 / 10, x0 = (w - cw) / 2, y0 = (h - ch) / 2;
        int ow = cw * 2, oh = ch * 2;
        byte[] o = new byte[ow * oh];
        for (int y = 0; y < oh; y++) {
            int fy = y & 1, row = (y0 + (y >> 1)) * stride + x0, out = y * ow;
            for (int x = 0; x < ow; x++) {
                int p = row + (x >> 1), v = d[p] & 255;
                if ((x & 1) == 1) v = v + (d[p + 1] & 255) >> 1;
                if (fy == 1) {
                    int q = d[p + stride] & 255;
                    if ((x & 1) == 1) q = q + (d[p + stride + 1] & 255) >> 1;
                    v = v + q >> 1;
                }
                o[out + x] = (byte) v;
            }
        }
        return decode(o, ow, oh, ow, oh);
    }

    /** Çok yakın ya da karanlık/kumlu görüntü: 2x2 ortalama. */
    private static String half(byte[] d, int stride, int w, int h) {
        int ow = w / 2, oh = h / 2;
        byte[] o = new byte[ow * oh];
        for (int y = 0; y < oh; y++) for (int x = 0; x < ow; x++) {
            int p = 2 * y * stride + 2 * x;
            o[y * ow + x] = (byte) ((d[p] & 255) + (d[p + 1] & 255) + (d[p + stride] & 255) + (d[p + stride + 1] & 255) >> 2);
        }
        return decode(o, ow, oh, ow, oh);
    }

    private static String decode(byte[] d, int stride, int rows, int w, int h) {
        try {
            return new QRCodeReader().decode(new BinaryBitmap(new HybridBinarizer(
                            new PlanarYUVLuminanceSource(d, stride, rows, 0, 0, w, h, false))),
                    Collections.singletonMap(DecodeHintType.TRY_HARDER, true)).getText();
        } catch (ReaderException e) { return null; }
    }
    private MirrorCode() { }
}
