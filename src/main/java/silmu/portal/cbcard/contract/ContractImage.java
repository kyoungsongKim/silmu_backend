package silmu.portal.cbcard.contract;
import java.io.*;
import java.util.*;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import javax.imageio.ImageIO;
import static silmu.portal.cbcard.settlement.MasterService.bad;
final class ContractImage {
    private ContractImage(){}
    static byte[] png(byte[] bytes) {
        if(bytes.length==0||bytes.length>200000)bad("cw.invalidSignature");
        try(var input=ImageIO.createImageInputStream(new ByteArrayInputStream(bytes))) {
            var readers=ImageIO.getImageReaders(input);if(!readers.hasNext()){bad("cw.invalidSignature");return null;}
            var reader=readers.next();try {
                reader.setInput(input);if(!reader.getFormatName().equalsIgnoreCase("png")||reader.getWidth(0)>2000||reader.getHeight(0)>2000)bad("cw.invalidSignature");
                var image=reader.read(0);
                if(inkBounds(image)==null)bad("cw.invalidSignature");var out=new ByteArrayOutputStream();ImageIO.write(image,"png",out);return out.toByteArray();
            }finally{reader.dispose();}
        }catch(IOException ex){bad("cw.invalidSignature");return null;}
    }
    static byte[] data(String data) {
        if(data==null||!data.startsWith("data:image/png;base64,")||data.length()>300000)bad("cw.invalidSignature");
        try{return png(Base64.getDecoder().decode(data.substring(22)));}catch(IllegalArgumentException ex){bad("cw.invalidSignature");return null;}
    }
    private static Rectangle inkBounds(BufferedImage image){
        int left=image.getWidth(),top=image.getHeight(),right=-1,bottom=-1;
        for(int y=0;y<image.getHeight();y++)for(int x=0;x<image.getWidth();x++){
            int pixel=image.getRGB(x,y);
            if((pixel>>>24)>16&&(((pixel>>16)&255)<240||((pixel>>8)&255)<240||(pixel&255)<240)){
                left=Math.min(left,x);top=Math.min(top,y);right=Math.max(right,x);bottom=Math.max(bottom,y);
            }
        }
        return right<0?null:new Rectangle(left,top,right-left+1,bottom-top+1);
    }
    // Render a copy into the signature slot; stored signature evidence remains unchanged.
    static byte[] display(byte[] bytes){
        try{
            var source=ImageIO.read(new ByteArrayInputStream(bytes));var bounds=inkBounds(source);
            var image=new BufferedImage(400,200,BufferedImage.TYPE_INT_ARGB);var pen=image.createGraphics();
            pen.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            double scale=Math.min(360.0/bounds.width,160.0/bounds.height);
            int width=(int)Math.round(bounds.width*scale),height=(int)Math.round(bounds.height*scale);
            pen.drawImage(source.getSubimage(bounds.x,bounds.y,bounds.width,bounds.height),(400-width)/2,(200-height)/2,width,height,null);pen.dispose();
            var out=new ByteArrayOutputStream();ImageIO.write(image,"png",out);return out.toByteArray();
        }catch(IOException ex){throw new UncheckedIOException(ex);}
    }
}
