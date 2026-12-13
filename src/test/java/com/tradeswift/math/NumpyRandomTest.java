package com.tradeswift.math;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;
import java.math.BigInteger;

class NumpyRandomTest {
    @Test
    void matchesNumpyPcg64AndNormalVectors() {
        long[] expected = {
                0xc621fbcd16d92688L, 0x705a5661a791ffc1L, 0xdbcd12c26eda1624L,
                0xb286b60e1600888dL, 0x181c01b5339381ebL
        };
        NumpyRandom raw = new NumpyRandom(42);
        for (long value : expected) assertEquals(value, raw.nextLong());
        double[] normals = {
                0.30471707975443135, -1.0399841062404955, 0.7504511958064572,
                0.9405647163912139, -1.9510351886538364, -1.302179506862318
        };
        NumpyRandom normal = new NumpyRandom(42);
        for (double value : normals) assertEquals(value, normal.normal(), 1e-13);
        double[] exponentials = {
                2.4042086039659947, 2.3361896558244535, 2.384760999874255,
                0.2797942898515832, 0.08643739969837702, 1.4526605157061507,
                1.4099606942575735, 3.1242959565494974, 0.0792941971835091,
                1.0465608465431644, 0.07043630679780821, 1.0890236280239596
        };
        NumpyRandom exponential = new NumpyRandom(42);
        for (double value : exponentials) assertEquals(value, exponential.standardExponential(), 1e-14);
        assertEquals(0xe3c5ebe285ac1625L, new NumpyRandom(4294967296L).nextLong());
        assertEquals(0xcfb443e389167cfdL, new NumpyRandom(BigInteger.ONE.shiftLeft(63)).nextLong());
        assertEquals(0xad5cc5f1a97c42b5L, new NumpyRandom(BigInteger.ONE.shiftLeft(128)).nextLong());
        NumpyRandom rejection = new NumpyRandom(42);
        for (int i = 0; i <= 5627; i++) {
            double value = rejection.normal();
            if (i == 194) assertEquals(-1.107045682043488, value, 1e-13);
            if (i == 5627) assertEquals(-4.389114584864837, value, 1e-13);
        }
        assertThrows(IllegalArgumentException.class, () -> new NumpyRandom(-1));
    }
}
