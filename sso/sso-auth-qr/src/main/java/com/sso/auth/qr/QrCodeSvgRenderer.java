package com.sso.auth.qr;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;

/**
 * Zero-dependency ISO/IEC 18004 QR Code encoder (Byte mode, ECC Level M, Versions 1-10)
 * that renders a crisp SVG and data URI for SSR templates.
 */
public final class QrCodeSvgRenderer {

    private static final int[] TOTAL_CODEWORDS = {0, 26, 44, 70, 100, 134, 172, 196, 242, 292, 346};
    private static final int[] EC_CODEWORDS_PER_BLOCK = {0, 10, 16, 26, 18, 24, 16, 18, 22, 22, 26};
    private static final int[] NUM_BLOCKS = {0, 1, 1, 1, 2, 2, 4, 4, 4, 5, 5};

    private QrCodeSvgRenderer() {
    }

    public static String toDataUri(String content, int pixelSize) {
        String svg = toSvg(content, pixelSize);
        return "data:image/svg+xml;base64,"
                + Base64.getEncoder().encodeToString(svg.getBytes(StandardCharsets.UTF_8));
    }

    public static String toSvg(String content, int pixelSize) {
        if (content == null || content.isEmpty()) {
            throw new IllegalArgumentException("QR content must not be blank");
        }
        byte[] rawBytes = content.getBytes(StandardCharsets.UTF_8);
        int version = selectVersion(rawBytes.length);
        byte[] dataCodewords = encodeDataCodewords(rawBytes, version);
        byte[] allCodewords = addEccAndInterleave(dataCodewords, version);

        int size = version * 4 + 17;
        boolean[][] modules = new boolean[size][size];
        boolean[][] isFunction = new boolean[size][size];

        drawFunctionPatterns(version, size, modules, isFunction);
        drawCodewords(allCodewords, size, modules, isFunction);

        int bestMask = selectBestMask(version, size, modules, isFunction);
        applyMask(bestMask, size, modules, isFunction);
        drawFormatBits(bestMask, size, modules, isFunction);

        int quietZone = 4;
        int viewBoxSize = size + quietZone * 2;
        StringBuilder path = new StringBuilder();
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                if (modules[y][x]) {
                    path.append('M').append(x + quietZone).append(',').append(y + quietZone)
                            .append("h1v1h-1z");
                }
            }
        }

        return "<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 "
                + viewBoxSize + " " + viewBoxSize
                + "\" width=\"" + pixelSize + "\" height=\"" + pixelSize
                + "\" shape-rendering=\"crispEdges\">"
                + "<rect width=\"100%\" height=\"100%\" fill=\"#ffffff\"/>"
                + "<path d=\"" + path + "\" fill=\"#0f172a\"/>"
                + "</svg>";
    }

    private static int selectVersion(int byteLength) {
        for (int v = 1; v <= 10; v++) {
            int dataCap = TOTAL_CODEWORDS[v] - EC_CODEWORDS_PER_BLOCK[v] * NUM_BLOCKS[v];
            int headerBits = (v < 10) ? 12 : 20; // 4-bit mode + 8/16-bit char count
            if (headerBits + byteLength * 8 <= dataCap * 8) {
                return v;
            }
        }
        throw new IllegalArgumentException("QR payload too long: " + byteLength + " bytes");
    }

    private static byte[] encodeDataCodewords(byte[] rawBytes, int version) {
        int dataCap = TOTAL_CODEWORDS[version] - EC_CODEWORDS_PER_BLOCK[version] * NUM_BLOCKS[version];
        List<Integer> bits = new ArrayList<>(dataCap * 8);

        // Byte mode indicator: 0100
        appendBits(bits, 0b0100, 4);
        int countBits = version < 10 ? 8 : 16;
        appendBits(bits, rawBytes.length, countBits);
        for (byte b : rawBytes) {
            appendBits(bits, b & 0xFF, 8);
        }

        int capacityBits = dataCap * 8;
        int terminator = Math.min(4, capacityBits - bits.size());
        appendBits(bits, 0, terminator);
        while (bits.size() % 8 != 0) {
            bits.add(0);
        }

        byte[] result = new byte[dataCap];
        int byteIndex = 0;
        for (int i = 0; i < bits.size(); i += 8) {
            int val = 0;
            for (int b = 0; b < 8; b++) {
                val = (val << 1) | bits.get(i + b);
            }
            result[byteIndex++] = (byte) val;
        }
        for (int pad = 0; byteIndex < dataCap; pad++) {
            result[byteIndex++] = (byte) ((pad % 2 == 0) ? 0xEC : 0x11);
        }
        return result;
    }

    private static void appendBits(List<Integer> bits, int value, int length) {
        for (int i = length - 1; i >= 0; i--) {
            bits.add((value >>> i) & 1);
        }
    }

    private static byte[] addEccAndInterleave(byte[] data, int version) {
        int numBlocks = NUM_BLOCKS[version];
        int ecLen = EC_CODEWORDS_PER_BLOCK[version];
        int totalLen = TOTAL_CODEWORDS[version];
        int shortBlockLen = data.length / numBlocks;
        int numShortBlocks = numBlocks - (data.length % numBlocks);

        byte[] divisor = rsComputeDivisor(ecLen);
        byte[][] dataBlocks = new byte[numBlocks][];
        byte[][] eccBlocks = new byte[numBlocks][];

        int offset = 0;
        for (int i = 0; i < numBlocks; i++) {
            int blockLen = shortBlockLen + (i < numShortBlocks ? 0 : 1);
            byte[] block = Arrays.copyOfRange(data, offset, offset + blockLen);
            offset += blockLen;
            dataBlocks[i] = block;
            eccBlocks[i] = rsComputeRemainder(block, divisor);
        }

        byte[] result = new byte[totalLen];
        int idx = 0;
        int maxDataLen = shortBlockLen + (numShortBlocks < numBlocks ? 1 : 0);
        for (int i = 0; i < maxDataLen; i++) {
            for (int b = 0; b < numBlocks; b++) {
                if (i < dataBlocks[b].length) {
                    result[idx++] = dataBlocks[b][i];
                }
            }
        }
        for (int i = 0; i < ecLen; i++) {
            for (int b = 0; b < numBlocks; b++) {
                result[idx++] = eccBlocks[b][i];
            }
        }
        return result;
    }

    private static byte[] rsComputeDivisor(int degree) {
        byte[] result = new byte[degree];
        result[degree - 1] = 1;
        int root = 1;
        for (int i = 0; i < degree; i++) {
            for (int j = 0; j < degree; j++) {
                result[j] = (byte) rsMultiply(result[j] & 0xFF, root);
                if (j + 1 < degree) {
                    result[j] ^= result[j + 1];
                }
            }
            root = rsMultiply(root, 0x02);
        }
        return result;
    }

    private static byte[] rsComputeRemainder(byte[] data, byte[] divisor) {
        byte[] result = new byte[divisor.length];
        for (byte b : data) {
            int factor = (b ^ result[0]) & 0xFF;
            System.arraycopy(result, 1, result, 0, result.length - 1);
            result[result.length - 1] = 0;
            for (int i = 0; i < result.length; i++) {
                result[i] ^= (byte) rsMultiply(divisor[i] & 0xFF, factor);
            }
        }
        return result;
    }

    private static int rsMultiply(int x, int y) {
        int z = 0;
        for (int i = 7; i >= 0; i--) {
            z = (z << 1) ^ ((z >>> 7) * 0x11D);
            z ^= ((y >>> i) & 1) * x;
        }
        return z;
    }

    private static void drawFunctionPatterns(int version, int size, boolean[][] modules, boolean[][] isFunction) {
        // Timing patterns
        for (int i = 0; i < size; i++) {
            boolean dark = (i % 2 == 0);
            setFunctionModule(6, i, dark, modules, isFunction);
            setFunctionModule(i, 6, dark, modules, isFunction);
        }

        // Finder patterns + separators
        drawFinderPattern(3, 3, size, modules, isFunction);
        drawFinderPattern(size - 4, 3, size, modules, isFunction);
        drawFinderPattern(3, size - 4, size, modules, isFunction);

        // Alignment patterns
        int[] alignPos = getAlignmentPatternPositions(version, size);
        for (int i = 0; i < alignPos.length; i++) {
            for (int j = 0; j < alignPos.length; j++) {
                boolean isCorner = (i == 0 && j == 0)
                        || (i == 0 && j == alignPos.length - 1)
                        || (i == alignPos.length - 1 && j == 0);
                if (!isCorner) {
                    drawAlignmentPattern(alignPos[i], alignPos[j], modules, isFunction);
                }
            }
        }

        // Reserve format info areas (filled later after masking)
        for (int i = 0; i <= 8; i++) {
            if (i != 6) {
                setFunctionModule(8, i, false, modules, isFunction);
                setFunctionModule(i, 8, false, modules, isFunction);
            }
        }
        for (int i = size - 8; i < size; i++) {
            setFunctionModule(8, i, false, modules, isFunction);
            setFunctionModule(i, 8, false, modules, isFunction);
        }
        // Dark module
        setFunctionModule(8, size - 8, true, modules, isFunction);

        // Version info for versions >= 7
        if (version >= 7) {
            drawVersionInfo(version, size, modules, isFunction);
        }
    }

    private static void drawFinderPattern(int cx, int cy, int size, boolean[][] modules, boolean[][] isFunction) {
        for (int dy = -4; dy <= 4; dy++) {
            for (int dx = -4; dx <= 4; dx++) {
                int x = cx + dx;
                int y = cy + dy;
                if (x >= 0 && x < size && y >= 0 && y < size) {
                    int dist = Math.max(Math.abs(dx), Math.abs(dy));
                    boolean dark = dist != 2 && dist != 4;
                    setFunctionModule(x, y, dark, modules, isFunction);
                }
            }
        }
    }

    private static void drawAlignmentPattern(int cx, int cy, boolean[][] modules, boolean[][] isFunction) {
        for (int dy = -2; dy <= 2; dy++) {
            for (int dx = -2; dx <= 2; dx++) {
                int dist = Math.max(Math.abs(dx), Math.abs(dy));
                setFunctionModule(cx + dx, cy + dy, dist != 1, modules, isFunction);
            }
        }
    }

    private static int[] getAlignmentPatternPositions(int version, int size) {
        if (version == 1) {
            return new int[0];
        }
        int numAlign = version / 7 + 2;
        int step = (version == 32) ? 26 : ((version * 4 + numAlign * 2 + 1) / (numAlign * 2 - 2)) * 2;
        int[] result = new int[numAlign];
        result[0] = 6;
        for (int i = numAlign - 1, pos = size - 7; i >= 1; i--, pos -= step) {
            result[i] = pos;
        }
        return result;
    }

    private static void drawVersionInfo(int version, int size, boolean[][] modules, boolean[][] isFunction) {
        int rem = version;
        for (int i = 0; i < 12; i++) {
            rem = (rem << 1) ^ ((rem >>> 11) * 0x1F25);
        }
        int bits = (version << 12) | rem;
        for (int i = 0; i < 18; i++) {
            boolean bit = ((bits >>> i) & 1) != 0;
            int a = size - 11 + (i % 3);
            int b = i / 3;
            setFunctionModule(a, b, bit, modules, isFunction);
            setFunctionModule(b, a, bit, modules, isFunction);
        }
    }

    private static void setFunctionModule(int x, int y, boolean dark, boolean[][] modules, boolean[][] isFunction) {
        modules[y][x] = dark;
        isFunction[y][x] = true;
    }

    private static void drawCodewords(byte[] data, int size, boolean[][] modules, boolean[][] isFunction) {
        int bitIndex = 0;
        int totalBits = data.length * 8;
        for (int right = size - 1; right >= 1; right -= 2) {
            if (right == 6) {
                right = 5;
            }
            for (int vert = 0; vert < size; vert++) {
                for (int j = 0; j < 2; j++) {
                    int x = right - j;
                    boolean upward = ((right + 1) & 2) == 0;
                    int y = upward ? (size - 1 - vert) : vert;
                    if (!isFunction[y][x] && bitIndex < totalBits) {
                        modules[y][x] = ((data[bitIndex >>> 3] >>> (7 - (bitIndex & 7))) & 1) != 0;
                        bitIndex++;
                    }
                }
            }
        }
    }

    private static int selectBestMask(int version, int size, boolean[][] modules, boolean[][] isFunction) {
        int bestMask = 0;
        int minPenalty = Integer.MAX_VALUE;
        for (int mask = 0; mask < 8; mask++) {
            applyMask(mask, size, modules, isFunction);
            drawFormatBits(mask, size, modules, isFunction);
            int penalty = computePenalty(size, modules);
            if (penalty < minPenalty) {
                minPenalty = penalty;
                bestMask = mask;
            }
            applyMask(mask, size, modules, isFunction); // unapply
        }
        return bestMask;
    }

    private static void applyMask(int mask, int size, boolean[][] modules, boolean[][] isFunction) {
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                if (!isFunction[y][x] && isMasked(mask, x, y)) {
                    modules[y][x] = !modules[y][x];
                }
            }
        }
    }

    private static boolean isMasked(int mask, int x, int y) {
        return switch (mask) {
            case 0 -> (x + y) % 2 == 0;
            case 1 -> y % 2 == 0;
            case 2 -> x % 3 == 0;
            case 3 -> (x + y) % 3 == 0;
            case 4 -> (x / 3 + y / 2) % 2 == 0;
            case 5 -> (x * y) % 2 + (x * y) % 3 == 0;
            case 6 -> ((x * y) % 2 + (x * y) % 3) % 2 == 0;
            case 7 -> ((x + y) % 2 + (x * y) % 3) % 2 == 0;
            default -> false;
        };
    }

    private static void drawFormatBits(int mask, int size, boolean[][] modules, boolean[][] isFunction) {
        // ECC Level M = 00
        int data = (0b00 << 3) | mask;
        int rem = data;
        for (int i = 0; i < 10; i++) {
            rem = (rem << 1) ^ ((rem >>> 9) * 0x537);
        }
        int bits = ((data << 10) | rem) ^ 0x5412;

        for (int i = 0; i <= 5; i++) {
            setFunctionModule(8, i, ((bits >>> i) & 1) != 0, modules, isFunction);
        }
        setFunctionModule(8, 7, ((bits >>> 6) & 1) != 0, modules, isFunction);
        setFunctionModule(8, 8, ((bits >>> 7) & 1) != 0, modules, isFunction);
        setFunctionModule(7, 8, ((bits >>> 8) & 1) != 0, modules, isFunction);
        for (int i = 9; i < 15; i++) {
            setFunctionModule(14 - i, 8, ((bits >>> i) & 1) != 0, modules, isFunction);
        }

        for (int i = 0; i < 8; i++) {
            setFunctionModule(size - 1 - i, 8, ((bits >>> i) & 1) != 0, modules, isFunction);
        }
        for (int i = 8; i < 15; i++) {
            setFunctionModule(8, size - 15 + i, ((bits >>> i) & 1) != 0, modules, isFunction);
        }
        setFunctionModule(8, size - 8, true, modules, isFunction);
    }

    private static int computePenalty(int size, boolean[][] modules) {
        int penalty = 0;
        // Rule 1: 5+ consecutive same-color modules in row/col
        for (int y = 0; y < size; y++) {
            penalty += lineRunPenalty(modules[y]);
        }
        for (int x = 0; x < size; x++) {
            boolean[] col = new boolean[size];
            for (int y = 0; y < size; y++) {
                col[y] = modules[y][x];
            }
            penalty += lineRunPenalty(col);
        }
        // Rule 2: 2x2 blocks
        for (int y = 0; y < size - 1; y++) {
            for (int x = 0; x < size - 1; x++) {
                boolean c = modules[y][x];
                if (c == modules[y][x + 1] && c == modules[y + 1][x] && c == modules[y + 1][x + 1]) {
                    penalty += 3;
                }
            }
        }
        // Rule 3: 1:1:3:1:1 pattern
        for (int y = 0; y < size; y++) {
            for (int x = 0; x <= size - 7; x++) {
                if (matchesFinderLike(modules, x, y, true)) {
                    penalty += 40;
                }
            }
        }
        for (int x = 0; x < size; x++) {
            for (int y = 0; y <= size - 7; y++) {
                if (matchesFinderLike(modules, x, y, false)) {
                    penalty += 40;
                }
            }
        }
        // Rule 4: dark ratio
        int darkCount = 0;
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                if (modules[y][x]) {
                    darkCount++;
                }
            }
        }
        int total = size * size;
        int k = Math.abs(darkCount * 20 - total * 10) / total;
        penalty += k * 10;
        return penalty;
    }

    private static int lineRunPenalty(boolean[] line) {
        int penalty = 0;
        int runLen = 1;
        for (int i = 1; i < line.length; i++) {
            if (line[i] == line[i - 1]) {
                runLen++;
                if (runLen == 5) {
                    penalty += 3;
                } else if (runLen > 5) {
                    penalty += 1;
                }
            } else {
                runLen = 1;
            }
        }
        return penalty;
    }

    private static boolean matchesFinderLike(boolean[][] m, int x, int y, boolean horizontal) {
        boolean[] pat = {true, false, true, true, true, false, true};
        for (int i = 0; i < 7; i++) {
            boolean val = horizontal ? m[y][x + i] : m[y + i][x];
            if (val != pat[i]) {
                return false;
            }
        }
        return true;
    }
}
