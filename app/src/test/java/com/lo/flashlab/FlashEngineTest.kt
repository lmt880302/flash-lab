package com.lo.flashlab

import com.lo.flashlab.engine.*
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs

class FlashEngineTest {
    private fun px(r:Int,g:Int,b:Int)= (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    private fun lum(p:Int)=FlashEngine.luminance(((p shr 16) and 255)/255f,((p shr 8) and 255)/255f,(p and 255)/255f)

    @Test fun falloffCenterStrongerThanCorner(){
        assertTrue(FlashEngine.falloffAt(.5f,.5f,.85f) > FlashEngine.falloffAt(0f,0f,.85f))
        assertEquals(1f, FlashEngine.falloffAt(.5f,.5f,.85f), .001f)
    }
    @Test fun highlightRolloffCompressesAndIsMonotonic(){
        assertEquals(.5f, FlashEngine.highlightRolloff(.5f,.72f,.1f), .001f)
        val a=FlashEngine.highlightRolloff(.9f,.72f,.1f); val b=FlashEngine.highlightRolloff(1.4f,.72f,.1f)
        assertTrue(a in .72f..1f); assertTrue(b>=a); assertTrue(b<=1f)
    }
    @Test fun flashGainDarkForegroundMoreThanBright(){
        assertTrue(FlashEngine.flashGain(.1f,1f,1f,1f) > FlashEngine.flashGain(.9f,1f,1f,1f)*3)
        assertEquals(0f, FlashEngine.flashGain(.1f,0f,1f,1f), .001f)
    }
    @Test fun filtersHaveDistinctParameters(){
        val sigs=FlashFilter.entries.map{ listOf(it.flashPower,it.backgroundDarken,it.contrastCurve,it.saturationMul,it.temperatureShift,it.grainAmount) }
        assertEquals(6, sigs.distinct().size)
        assertTrue(FlashFilter.Y2K.flashPower > FlashFilter.SOFT.flashPower)
        assertTrue(FlashFilter.NIGHT.backgroundDarken > FlashFilter.SOFT.backgroundDarken)
        assertTrue(FlashFilter.RICOH.temperatureShift < FlashFilter.FUJIFILM.temperatureShift)
    }
    @Test fun centerSubjectBrightenedMoreThanCorners(){
        val w=64; val h=64; val img=IntArray(w*h){ px(70,65,60) }
        val out=FlashEngine.process(img,w,h,FlashFilter.RICOH,Adjustments())
        val center=lum(out[(h/2)*w+w/2]); val corner=lum(out[0])
        assertTrue("center $center corner $corner", center > corner + .08f)
        assertTrue(center > lum(img[0]))
    }
    @Test fun zeroStrengthReturnsOriginal(){
        val img=IntArray(16*16){ px(it%200+20,100,80) }
        val out=FlashEngine.process(img,16,16,FlashFilter.Y2K,Adjustments(filterStrength=0f))
        assertArrayEquals(img,out)
    }
    @Test fun exposureSliderBrightens(){
        val img=IntArray(32*32){ px(90,90,90) }
        val base=FlashEngine.process(img,32,32,FlashFilter.SOFT,Adjustments())
        val up=FlashEngine.process(img,32,32,FlashFilter.SOFT,Adjustments(exposure=60f))
        assertTrue(lum(up[16*32+16]) > lum(base[16*32+16]))
    }
    @Test fun saturationSliderIncreasesColorSpread(){
        val img=IntArray(32*32){ px(160,90,70) }
        fun spread(p:Int)= ((p shr 16) and 255)- (p and 255)
        val base=FlashEngine.process(img,32,32,FlashFilter.SOFT,Adjustments())
        val sat=FlashEngine.process(img,32,32,FlashFilter.SOFT,Adjustments(saturation=100f))
        assertTrue(spread(sat[16*32+16]) > spread(base[16*32+16]))
    }
    @Test fun differentFiltersProduceDifferentPixels(){
        val img=IntArray(48*48){ px(120,95,80) }
        val outs=FlashFilter.entries.map{ FlashEngine.process(img,48,48,it,Adjustments())[24*48+24] }
        assertTrue(outs.distinct().size>=5)
    }
    @Test fun grainIsDeterministic(){
        val img=IntArray(32*32){ px(110,110,110) }
        val a=FlashEngine.process(img,32,32,FlashFilter.Y2K,Adjustments(grain=80f))
        val b=FlashEngine.process(img,32,32,FlashFilter.Y2K,Adjustments(grain=80f))
        assertArrayEquals(a,b)
        assertTrue(a.distinct().size>10)
    }
    @Test fun highlightsNotBlownToPureWhiteEverywhere(){
        val img=IntArray(64*64){ px(215,205,195) }
        val out=FlashEngine.process(img,64,64,FlashFilter.RICOH,Adjustments())
        val whites=out.count{ (it and 0xFFFFFF)==0xFFFFFF }
        assertTrue("whites=$whites", whites < out.size/2)
    }
    @Test fun skinDetection(){
        assertTrue(FlashEngine.skinLikelihood(.85f,.62f,.48f) > .2f)
        assertEquals(0f, FlashEngine.skinLikelihood(.2f,.4f,.8f), .001f)
    }
}
