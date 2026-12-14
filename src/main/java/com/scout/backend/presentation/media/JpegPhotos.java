package com.scout.backend.presentation.media;
import javax.imageio.ImageIO;
import java.io.*;
/** Bounded JPEG decoding and re-encoding strips uploaded metadata. */
public final class JpegPhotos {
    private JpegPhotos() {}
    public static byte[] normalize(byte[] input) throws IOException {
        if(input.length<3 || input.length>2097152 || input[0]!=(byte)0xff || input[1]!=(byte)0xd8)throw new IOException("Invalid JPEG");
        try(var stream=ImageIO.createImageInputStream(new ByteArrayInputStream(input))) {
            var readers=ImageIO.getImageReaders(stream);if(!readers.hasNext())throw new IOException("Invalid JPEG");
            var reader=readers.next();
            try {
                reader.setInput(stream);int w=reader.getWidth(0),h=reader.getHeight(0);
                if(!reader.getFormatName().equalsIgnoreCase("JPEG") || w<1 || h<1 || w>2048 || h>2048 || (long)w*h>4194304)throw new IOException("Invalid dimensions");
                var image=reader.read(0);var output=new ByteArrayOutputStream();
                if(!ImageIO.write(image,"jpeg",output) || output.size()>2097152)throw new IOException("Invalid JPEG");
                return output.toByteArray();
            } finally {reader.dispose();}
        }
    }
}
