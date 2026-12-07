package app.personalwardrobe;


import java.util.*;

public final class PickThingsCheck {
    private static int checks;
    private static void check(boolean ok,String why) { checks++; if(!ok)throw new AssertionError(why); }
    private static void put(Closet c,String id,String category,String color) {
        c.putPiece(new Closet.Piece(id,id,category,color,"Casual","",true));
    }

    public static void main(String[] args) {
        Closet c=new Closet();
        put(c,"shirt","Shirts","White"); put(c,"tee","T-shirts","Blue");
        put(c,"trousers","Pants","Tan"); put(c,"shorts","Shorts","Olive"); put(c,"pyjamas","Night pants","Navy");
        put(c,"denim jacket","Layers","Blue"); put(c,"grey hoodie","Layers","Grey"); put(c,"wool sweater","Layers","Cream");
        put(c,"trainers","Shoes","White"); put(c,"loafers","Shoes","Brown");
        List<String> picks=Arrays.asList("Shirt","T-shirt","Shorts","Pants","Jacket","Hoodie");
        List<Closet.Fit> looks=PickThings.options(c,"Weekend",picks,749);
        check(looks.size()==16,"2 x 2 x 2 x 2 small wardrobe should produce all 16 combinations");
        Set<String> keys=new HashSet<>();
        for(Closet.Fit look:looks) {
            List<String> ids=look.pieces();
            check(keys.add(Closet.combination(ids))&&ids.size()==4,"duplicate or incomplete");
            check(ids.contains("shirt")!=ids.contains("tee"),"top OR semantics");
            check(ids.contains("trousers")!=ids.contains("shorts"),"bottom OR semantics");
            check(ids.contains("denim jacket")!=ids.contains("grey hoodie"),"layer OR semantics");
            check(ids.contains("trainers")!=ids.contains("loafers"),"footwear");
            check(c.canWear(look),"unavailable piece");
        }
        check(PickThings.options(c,"Weekend",picks,749).equals(looks),"seed must recreate order");
        check(!PickThings.options(c,"Weekend",picks,750).equals(looks),"new seed should vary order");
        List<Closet.Fit> sleep=PickThings.options(c,"",Arrays.asList("Night pants"),2);
        check(!sleep.isEmpty()&&sleep.stream().allMatch(f->f.pieces().contains("pyjamas")&&!f.pieces().contains("trainers")&&!f.pieces().contains("loafers")),"bedtime guard");
        List<Closet.Fit> overnight=PickThings.options(c,"Weekend trip",Arrays.asList("Night pants"),3);
        check(!overnight.isEmpty() && overnight.stream().allMatch(f->f.occasion().equals("Weekend trip") && f.pieces().contains("pyjamas") && f.pieces().size()==2),"explicit night pants on overnight trip");
        check(PickThings.options(c,"Date night",Arrays.asList("Night pants","Pants"),4).stream().allMatch(f->f.pieces().contains("trousers")),"other checked bottom still usable");
        c.setReady("shirt",false);
        check(PickThings.options(c,"Weekend",Arrays.asList("Shirt","Pants"),5).isEmpty(),"required unready top");
        c.setReady("shirt",true);
        List<Closet.Fit> jacket=PickThings.options(c,"Weekend",Arrays.asList("Jacket"),6);
        check(!jacket.isEmpty()&&jacket.stream().allMatch(f->f.pieces().contains("denim jacket")&&f.pieces().size()==4),"complete unspecified body slots");
        Closet.Fit a=new Closet.Fit("a","Check and khaki","Office","cover",Arrays.asList("shirt","trousers","loafers"));
        Closet.Fit b=new Closet.Fit("b","Check and olive","Office","",Arrays.asList("shirt","shorts","loafers"));
        c.fits.add(a); c.fits.add(b);
        c.logWear(new Closet.Wear("wear","2026-01-01",a.name(),a.id(),a.pieces(),"Work"),a);
        c.setReady("shirt",true);c.setReady("trousers",true);
        List<Closet.Fit> rotated=PickThings.options(c,"Office",Arrays.asList("Shirt","Pants"),7);
        check(rotated.stream().noneMatch(f->Closet.combination(f.pieces()).equals(Closet.combination(a.pieces()))),"held comp cannot bypass via generated alias");
        check(PickThings.options(c,"Office",Collections.emptyList(),1).isEmpty(),"no selected categories");

        Closet tiny=new Closet();
        put(tiny,"one top","Shirts","White"); put(tiny,"one bottom","Pants","Navy");
        put(tiny,"arbitrary name","Jackets","Grey");
        put(tiny,"another arbitrary name","Hoodies","Cream");
        Closet.Fit sole=PickThings.options(tiny,"Weekend",Arrays.asList("Jacket"),10).get(0);
        check(sole.pieces().contains("arbitrary name"),"canonical jacket without name hint");
        check(PickThings.options(tiny,"Weekend",Arrays.asList("Hoodie"),10).get(0).pieces().contains("another arbitrary name"),"canonical hoodie without name hint");
        tiny.logWear(new Closet.Wear("tiny","2026-01-02",sole.name(),"",sole.pieces(),"Weekend"),sole);
        tiny.setReady("one top",true); tiny.setReady("one bottom",true);
        check(!PickThings.options(tiny,"Weekend",Arrays.asList("Jacket"),10).isEmpty(),"single feasible layered combination must stay eligible");
        Closet large=new Closet();
        for(int i=0;i<75;i++) {
            put(large,"shirt"+i,"Shirts","White");put(large,"pants"+i,"Pants","Navy");
            put(large,"jacket "+i,"Layers","Grey");put(large,"shoes"+i,"Shoes","Brown");
        }
        List<Closet.Fit> bounded=PickThings.options(large,"Work",Arrays.asList("Shirt","Pants","Jacket"),8);
        check(!bounded.isEmpty()&&bounded.size()<=128,"bounded output on 31 million combinations");
        System.out.println("Passed "+checks+" picker checks including readiness, rotation, deterministic randomization and a large closet.");
    }
}