package tr.interfon.personeltakip;

import java.io.*;
import java.text.Normalizer;
import java.util.*;
import java.util.zip.*;
import javax.xml.parsers.SAXParserFactory;
import org.xml.sax.*;
import org.xml.sax.helpers.DefaultHandler;

final class StaffSheet {
    static final class Person {
        String site=""; final String name, duty, login, tc, phone;
        Person(String name,String duty,String tc,String phone) {
            this.phone=phone.replaceFirst("[.]0+$","");
            this.tc=tc.replaceFirst("[.]0+$","");
            this.name=name; this.duty=duty;
            login=normalize(name);
        }
    }
    static boolean valid(String tc) {
        if(!tc.matches("[1-9][0-9]{10}"))return false;
        int odd=0,even=0;
        for(int i=0;i<9;i++)if(i%2==0)odd+=tc.charAt(i)-48;else even+=tc.charAt(i)-48;
        int tenth=(odd*7-even+40)%10;
        return tenth==tc.charAt(9)-48 && (odd+even+tenth)%10==tc.charAt(10)-48;
    }
    static String normalize(String value) {
        return Normalizer.normalize(value.replace('ı','i').replace('İ','i').toLowerCase(Locale.ROOT),
            Normalizer.Form.NFD).replaceAll("[^a-z0-9]","");
    }
    static List<Person> parse(InputStream source) throws Exception {
        if (source==null) throw new IOException("Dosya açılamadı.");
        byte[] sheet=null,strings=null;
        try (ZipInputStream zip=new ZipInputStream(new BufferedInputStream(source))) {
            ZipEntry z;
            int remaining=20*1024*1024,entries=0;
            byte[] buf=new byte[8192];
            while ((z=zip.getNextEntry())!=null) {
                if (++entries>500) throw new IOException("Excel dosyası çok büyük.");
                String path=z.getName();
                boolean use=path.equals("xl/sharedStrings.xml")||path.equals("xl/worksheets/sheet1.xml");
                ByteArrayOutputStream bytes=new ByteArrayOutputStream();
                int n;
                while ((n=zip.read(buf))!=-1) {
                    if ((remaining-=n)<0) throw new IOException("Excel dosyası çok büyük.");
                    if (use) bytes.write(buf,0,n);
                }
                if(path.equals("xl/sharedStrings.xml")) strings=bytes.toByteArray();
                if(path.equals("xl/worksheets/sheet1.xml")) sheet=bytes.toByteArray();
            }
        }
        if(sheet==null) throw new IOException("İlk sayfa bulunamadı. .xlsx dosyası seçin.");
        Rows rows=new Rows();
        if(strings!=null) read(strings,rows);
        read(sheet,rows);
        if(rows.people.isEmpty()) throw new IOException("Personel Adı, Tc No ve Görevi başlıkları ile personel satırlarını kontrol edin.");
        return rows.people;
    }
    static void read(byte[] xml,Rows handler) throws Exception {
        String raw=new String(xml, java.nio.charset.StandardCharsets.UTF_8);
        if (raw.contains("<!DOCTYPE") || raw.contains("<!ENTITY") || raw.indexOf(0)>=0)
            throw new IOException("Desteklenmeyen Excel içeriği.");
        SAXParserFactory f=SAXParserFactory.newInstance();
        f.setNamespaceAware(true);
        f.newSAXParser().parse(new InputSource(new StringReader(raw)),handler);
    }
    static final class Rows extends DefaultHandler {
        final List<String> pool=new ArrayList<>();
        final List<Person> people=new ArrayList<>();
        final Map<String,String> data=new HashMap<>();
        String site,name,duty,tc,phone,col,type;
        boolean capture;
        final StringBuilder b=new StringBuilder();
        public InputSource resolveEntity(String a,String b)throws SAXException{throw new SAXException("Dış kaynak desteklenmiyor.");}
        public void startElement(String ns,String s,String q,Attributes a){
            if(s.equals("row"))data.clear();
            if(s.equals("si")||s.equals("c")) b.setLength(0);
            if(s.equals("c")){
                col=String.valueOf(a.getValue("r")).replaceAll("[0-9]","");
                type=a.getValue("t");
            }
            if(s.equals("v")||s.equals("t"))capture=true;
        }
        public void characters(char[] ch,int start,int n){if(capture)b.append(ch,start,n);}
        public void endElement(String ns,String s,String q)throws SAXException{
            if(s.equals("v")||s.equals("t"))capture=false;
            if(s.equals("si"))pool.add(b.toString());
            if(s.equals("c")){
                String value=b.toString().trim();
                if("s".equals(type)&&!value.isEmpty())value=pool.get(Integer.parseInt(value)).trim();
                data.put(col,value);
            }
            if(!s.equals("row"))return;
            if(name==null){
                String x=null,y=null,z=null;
                for(String key:data.keySet()){
                    String v=normalize(data.get(key));
                    if(v.equals("calismayeri"))site=key;if(v.equals("personeladi")) x=key;
                    if(v.equals("telefon")||v.equals("telefonno")||v.equals("telefonnumarasi"))phone=key;
                    if(v.equals("tcno")||v.equals("tckimlikno")) z=key;
                    if(v.equals("gorevi")) y=key;
                }
                if(x!=null&&y!=null&&z!=null){ tc=z;name=x;duty=y; }
                return;
            }
            String text=data.getOrDefault(name,"").trim();
            if(text.isEmpty()||normalize(text).equals("personeladi"))return;
            Person item=new Person(text,data.getOrDefault(duty,"").trim(),data.getOrDefault(tc,"").trim(),phone==null?"":data.getOrDefault(phone,"").trim());
            if(site!=null)item.site=data.getOrDefault(site,"").trim();if(item.login.isEmpty()||item.login.length()>80||text.length()>150||item.duty.length()>120)
                throw new SAXException("Geçersiz personel satırı: "+text);
            if(people.size()>=250)throw new SAXException("Bir dosyada en fazla 250 personel seçin.");
            people.add(item);
        }
    }
}
