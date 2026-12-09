package com.scout.backend.presentation.onboarding;
import java.awt.image.BufferedImage;
import java.io.*;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;
class OnboardingPhotoTests {
    @Test void onlyBoundedDecodableJpegIsPersisted()throws Exception {
        var bytes=new ByteArrayOutputStream();ImageIO.write(new BufferedImage(64,64,BufferedImage.TYPE_INT_RGB),"jpeg",bytes);
        byte[] normalized=OnboardingController.normalize(bytes.toByteArray());
        assertThat(ImageIO.read(new ByteArrayInputStream(normalized)).getWidth()).isEqualTo(64);
        for(byte[] invalid:new byte[][]{new byte[0],new byte[2097153],new byte[]{(byte)255,(byte)216,3}})
            assertThatThrownBy(()->OnboardingController.normalize(invalid)).isInstanceOf(IOException.class);
        bytes.reset();ImageIO.write(new BufferedImage(2049,2,BufferedImage.TYPE_INT_RGB),"jpeg",bytes);
        byte[] wide=bytes.toByteArray();assertThatThrownBy(()->OnboardingController.normalize(wide)).isInstanceOf(IOException.class);
    }
}
