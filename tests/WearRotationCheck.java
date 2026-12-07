package app.personalwardrobe;

import java.util.*;
import org.json.*;

public final class WearRotationCheck {
    private static final String DAY = "2026-01-10";
    private static int checks;

    private static void check(boolean yes, String message) { checks++; if (!yes) throw new AssertionError(message); }
    private static Closet.Fit fit(String id, String tag, String... pieces) {
        return new Closet.Fit(id, id.isEmpty() ? "Generated" : "Look " + id, tag, "", Arrays.asList(pieces));
    }
    private static Closet.Wear log(Closet c, Closet.Fit f, String tag, String date, boolean whole) {
        Closet.Wear w = new Closet.Wear(UUID.randomUUID().toString(), date, f.name(), f.id(), f.pieces(), tag);
        c.logWear(w, whole ? f : null);
        return w;
    }
    private static WearRotation work(Closet c) { return WearRotation.forOccasion(c, "Office", Collections.emptyList()); }
    public static void main(String[] args) throws Exception {
        Closet c = new Closet();
        for (int i=0;i<10;i++) {
            c.putPiece(new Closet.Piece("p"+i, "Pants "+i, "Pants","Navy","Formal","",true));
            c.fits.add(fit("s"+i, "Work", "p"+i));
        }
        Closet.Fit a=c.fits.get(0), b=c.fits.get(1), alias=fit("alias","Office","p0"), generated=fit("","Office","p0");
        c.fits.add(alias);
        log(c,a,"Office",DAY,true);
        check(work(c).remaining(a)==8 && work(c).remaining(alias)==8 && work(c).remaining(generated)==8,"exact aliases and initial threshold");
        check(!c.piece("p0").ready() && work(c).inPool(generated),"dirty fit belongs to pool");
        c.setReady("p0",true);
        check(!work(c).eligible(a),"washing does not reset rotation");
        log(c,b,"Office",DAY,true); log(c,b,"Work",DAY,true); log(c,fit("","Work","p1"),"Work",DAY,true);
        check(work(c).remaining(a)==7,"duplicate other only counted once");
        log(c,c.fits.get(2),"Date",DAY,true); log(c,c.fits.get(3),"Work",DAY,false);
        check(work(c).remaining(a)==7,"individual and unrelated occasion ignored");
        for(int i=2;i<=7;i++) log(c,c.fits.get(i),"Work",DAY,true);
        check(work(c).remaining(a)==1 && !work(c).eligible(generated),"seven distinct");
        Closet.Wear boundary=log(c,c.fits.get(8),"Work",DAY,true);
        check(work(c).eligible(a)&&work(c).eligible(generated),"eighth distinct inclusive");
        check(work(c).order(c.fits.get(9))==-1 && work(c).order(a)<work(c).order(b),"never worn then oldest");
        c.removeWear(boundary);
        check(work(c).remaining(a)==1,"undo changes rotation");
        log(c,c.fits.get(8),"Work","2026-01-01",true);
        check(work(c).remaining(a)==1,"late entry older date cannot advance rotation");
        log(c,a,"Work","2026-01-11",true);
        check(work(c).remaining(a)==8,"new wear starts another cycle");

        Closet small=new Closet(); small.fits.addAll(Arrays.asList(a,b,alias));
        log(small,a,"",DAY,true);
        check(work(small).remaining(a)==1,"two identities with alias and inferred occasion");
        log(small,b,"Work",DAY,true);
        check(work(small).eligible(a),"small closet rotation completes");
        small.fits.remove(b);
        check(work(small).eligible(a),"one unique outfit stays eligible");
        Closet fallback=new Closet(); Closet.Fit x=fit("","Travel","j","k"),y=fit("","Travel","l","m");
        log(fallback,x,"Travel",DAY,true);
        WearRotation generatedPool=WearRotation.forOccasion(fallback,"Travel",Arrays.asList(x,y,x));
        check(!generatedPool.hasSavedPool()&&generatedPool.remaining(x)==1,"generated fallback pool");
        log(fallback,y,"Travel",DAY,true);
        check(WearRotation.forOccasion(fallback,"Travel",Arrays.asList(x,y)).eligible(x),"generated event advances rotation");
        check(work(c).heldLooks().stream().anyMatch(f->f.pieces().equals(a.pieces())),"held compositions available");

        JSONObject old=c.json().put("version",2);
        JSONArray hist=old.getJSONArray("history"); for(int i=0;i<hist.length();i++)hist.getJSONObject(i).remove("outfitWear");
        Closet migrated=Closet.read(old.toString()); check(work(migrated).remaining(a)==8,"legacy identified saved fit");
        Closet.Fit renamed=new Closet.Fit(a.id(),"Renamed","Office","",Arrays.asList("p0x"));
        c.fits.set(0,renamed);
        check(work(c).remaining(renamed)==8,"saved id survives edit");
        check(!WearRotation.occasionKey("date night").equals(WearRotation.occasionKey("office meeting")),"unrelated occasions");
        check(WearRotation.occasionKey("Evening class").equals(WearRotation.occasionKey(" EVENING-CLASS ")),"custom normalization");
        System.out.println("Passed " + checks + " distinct-wear rotation checks.");
    }
}