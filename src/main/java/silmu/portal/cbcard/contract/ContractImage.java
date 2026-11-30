package silmu.portal.cbcard.contract;
import java.io.*;
import java.util.*;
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
                var image=reader.read(0);boolean ink=false;
                for(int y=0;y<image.getHeight()&&!ink;y++)for(int x=0;x<image.getWidth();x++){int pixel=image.getRGB(x,y);if((pixel>>>24)>16&&(((pixel>>16)&255)<240||((pixel>>8)&255)<240||(pixel&255)<240)){ink=true;break;}}
                if(!ink)bad("cw.invalidSignature");var out=new ByteArrayOutputStream();ImageIO.write(image,"png",out);return out.toByteArray();
            }finally{reader.dispose();}
        }catch(IOException ex){bad("cw.invalidSignature");return null;}
    }
    static byte[] data(String data) {
        if(data==null||!data.startsWith("data:image/png;base64,")||data.length()>300000)bad("cw.invalidSignature");
        try{return png(Base64.getDecoder().decode(data.substring(22)));}catch(IllegalArgumentException ex){bad("cw.invalidSignature");return null;}
    }
}
