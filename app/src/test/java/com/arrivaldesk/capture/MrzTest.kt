package com.arrivaldesk.capture
import org.junit.Assert.*
import org.junit.Test
class MrzTest {
    @Test fun syntheticPassports(){
        val sample="P<UTOEXAMPLE<<ALEX".padEnd(44,'<')+"\n"+"X000000012UTO9001158<3512311<<<<<<<<<<<<<<04"
        assertTrue(Mrz.parse(sample).valid)
        assertFalse(Mrz.parse(sample.replace("X000000012","X000000013")).valid)
        assertFalse(Mrz.parse(sample.dropLast(1)).valid)
        assertEquals("TD3",Mrz.parse(sample).format)
        assertEquals(1,Mrz.candidates(sample,"Auto").size)
        assertEquals(0,Mrz.candidates(sample,"TD1").size)
    }
    @Test fun documentFormatsAndChecks(){
        val doc="TEST00001";val dob="900115";val exp="350123"
        val a="I<UTO"+doc+Mrz.digit(doc)+"<".repeat(15)
        val b=dob+Mrz.digit(dob)+"<"+exp+Mrz.digit(exp)+"UTO"+"<".repeat(11)
        val td1=a+"\n"+b+Mrz.digit(a.substring(5)+b.substring(0,7)+b.substring(8,15)+b.substring(18,29))+"\n"+"SPECIMEN<<TEST".padEnd(30,'<')
        val td2a="I<UTOSPECIMEN<<TEST".padEnd(36,'<')
        val td2b=doc+Mrz.digit(doc)+"UTO"+dob+Mrz.digit(dob)+"<"+exp+Mrz.digit(exp)+"<".repeat(7)
        val td2=td2a+"\n"+td2b+Mrz.digit(td2b.substring(0,10)+td2b.substring(13,20)+td2b.substring(21))
        assertTrue(Mrz.parse(td1).valid);assertTrue(Mrz.parse(td2).valid)
        assertFalse(Mrz.parse(td1.replace(doc,"TEST00002")).valid)
        assertTrue("Names not covered by checksum; must be visually reviewed",Mrz.parse(td2.replace("SPECIMEN","SPECIMAN")).valid)
        assertEquals(1,Mrz.candidates("NOISE\n"+td2+"\nNOISE","Auto").size)
    }
    @Test fun namesNotReconstructed(){
        val sample="P<UTOKELLER<<KARL<OWEN".padEnd(44,'<')+"\n"+"K9OQDB1826UTO7509236<3512311<<<<<<<<<<<<<<00"
        val r=Mrz.parse(sample)
        assertTrue(r.valid)
        assertTrue(r.raw.contains("KELLER<<KARL"))
    }
}
