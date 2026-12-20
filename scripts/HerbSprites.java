import java.awt.image.BufferedImage;
import java.io.File;
import javax.imageio.ImageIO;

// Run from the project root with java scripts/HerbSprites.java
class HerbSprites {
    static BufferedImage tile;
    static int[][] colors = {
        {0x214326,0x34733b,0x75ad36,0xbddd52},
        {0x134337,0x187957,0x38b684,0x90efbc},
        {0x425429,0x73933c,0xeab136,0xfffcef},
        {0x28433b,0x55926c,0x7947ae,0xd39bfa}
    };
    static int kind;
    static void dot(int x,int y,int index){
        if(x>=0 && x<16 && y>=0 && y<16)
            tile.setRGB(x,y,0xff000000 | colors[kind][index]);
    }
    static void plant(int x,int bottom,int age){
        int top=Math.max(0,bottom-2-age*2+(age>=5?1:0));
        for(int y=bottom;y>=top;y--) dot(x,y,1);
        for(int y=bottom-1;y>=top;y-=2){
            int dir=((bottom-y)%4==1)?1:-1;
            int size=Math.min(4,1+age/2);
            if(kind>=2) size=Math.min(size,2);
            for(int j=1;j<=size;j++){
                int u=x+j*dir,v=y-j/2;
                dot(u,v,0);
                dot(u,v-1,kind<2?2:1);
                if(kind<2 && j>1)dot(u,v-2,age==7||j==size?3:2);
                if(kind<2 && age==7 && j==size)dot(u-dir,v-1,3);
            }
        }
        if(age<6 || kind<2) {
            dot(x,top-1,kind<2?3:1);
            dot(x-1,top,kind<2?2:1);
        } else if(kind==2){
            for(int i=-1;i<=1;i++){
                dot(x+i,top+1,3); dot(x,top+i+1,3);
            }
            if(age==7){ dot(x-2,top+1,3);dot(x+2,top+1,3);dot(x,top+3,3); }
            dot(x,top+1,2);
        } else {
            for(int i=0;i<(age==7?6:3);i++){
                dot(x,top+i,2);
                dot(x+(i%2==0?1:-1),top+i,3);
            }
        }
    }
    static void save(String name) throws Exception {
        var file=new File("src/client/resources/assets/wagyumon/textures/"+name+".png");
        file.getParentFile().mkdirs();
        ImageIO.write(tile,"png",file);
    }
    static void reset(){tile=new BufferedImage(16,16,BufferedImage.TYPE_INT_ARGB);}
    public static void main(String[] args) throws Exception {
        for(String name:new String[]{"tea","mint","chamomile","lavender"}){
            for(int age=0;age<8;age++){
                reset();
                plant(4,15,age);
                plant(11,15,age);
                if(age>=3)plant(8,15,age-2);
                save("block/"+name+"_stage"+age);
            }
            reset();
            for(int[] seed:new int[][]{{3,10},{8,8},{11,3},{4,4},{11,12}}){
                int x=seed[0],y=seed[1];
                for(int i=0;i<3;i++){
                    dot(x+i,y+1,0);dot(x+i,y,i==0?1:2);
                }
                dot(x+1,y-1,3);dot(x+2,y-1,2);
            }
            save("item/"+name+"_seeds");
            reset();
            plant(6,14,6);plant(10,14,7);
            for(int x=5;x<=11;x++)tile.setRGB(x,12,0xffd59c51);
            save("item/"+name+(kind<2?"_leaves":""));
            kind++;
        }
        reset(); kind=0;
        for(int x=1;x<15;x++){
            int dist=Math.abs(x-8);
            for(int y=5+dist/2;y<=13-dist/3;y++)
                dot(x,y,y==13-dist/3?0:y>=10?1:y==5+dist/2||((x+3*y)%7==0)?3:2);
        }
        dot(2,13,2);dot(13,13,1);dot(4,7,3);
        save("item/matcha");
    }
}
