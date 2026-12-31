package silmu.portal.cbcard.contract;

import static org.assertj.core.api.Assertions.*;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.*;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;

class ContractImageTest {
    @Test void displayEnlargesOffCentreInkWithoutChangingStoredBytes()throws Exception{
        for(boolean opaque:new boolean[]{false,true}){
            var source=new BufferedImage(600,160,BufferedImage.TYPE_INT_ARGB);var pen=source.createGraphics();
            if(opaque){pen.setColor(Color.WHITE);pen.fillRect(0,0,600,160);}
            pen.setColor(Color.BLACK);pen.fillRect(480,100,10,20);pen.dispose();
            var bytes=new ByteArrayOutputStream();ImageIO.write(source,"png",bytes);byte[] original=bytes.toByteArray(),copy=original.clone();
            var display=ImageIO.read(new ByteArrayInputStream(ContractImage.display(original)));
            assertThat(original).isEqualTo(copy);assertThat(display.getWidth()).isEqualTo(400);assertThat(display.getHeight()).isEqualTo(200);
            assertThat(display.getRGB(200,100)&0xFFFFFF).isZero();assertThat(display.getRGB(200,100)>>>24).isEqualTo(255);
            assertThat(display.getRGB(0,0)>>>24).isZero();
            int black=0;for(int y=0;y<200;y++)for(int x=0;x<400;x++){int pixel=display.getRGB(x,y);if((pixel>>>24)>16&&(pixel&0xFFFFFF)<0x808080)black++;}
            assertThat(black).isGreaterThan(10000);
        }
    }
}
