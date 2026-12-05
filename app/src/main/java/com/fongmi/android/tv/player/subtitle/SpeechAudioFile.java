package com.fongmi.android.tv.player.subtitle;

import androidx.annotation.Nullable;
import androidx.media3.common.C;
import androidx.media3.common.Format;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.util.WavUtil;
import androidx.media3.muxer.BufferInfo;
import androidx.media3.muxer.FileOutputStreamSeekableMuxerOutput;
import androidx.media3.muxer.MuxerException;
import androidx.media3.muxer.WavMuxer;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;

final class SpeechAudioFile {

    private SpeechAudioFile() {
    }

    static void write(File file, ByteBuffer pcm, int sampleRate, int channels) throws IOException {
        Format format = new Format.Builder().setSampleMimeType(MimeTypes.AUDIO_RAW).setPcmEncoding(C.ENCODING_PCM_16BIT)
                .setSampleRate(sampleRate).setChannelCount(channels).build();
        try (WavMuxer output = new WavMuxer(new FileOutputStreamSeekableMuxerOutput(new FileOutputStream(file)))) {
            int track = output.addTrack(format);
            output.writeSampleData(track, pcm, new BufferInfo(0, pcm.remaining(), 0));
        } catch (MuxerException error) {
            throw new IOException(error);
        }
    }

    static Pcm read(File file) throws IOException {
        ByteBuffer wav = ByteBuffer.wrap(Files.readAllBytes(file.toPath()));
        if (wav.remaining() < 12 || wav.getInt(0) != WavUtil.RIFF_FOURCC || wav.getInt(8) != WavUtil.WAVE_FOURCC) throw new IOException("Invalid speech WAV");
        wav.position(12);
        ByteBuffer format = null;
        while (wav.remaining() >= 8) {
            int chunk = wav.getInt();
            int size = Integer.reverseBytes(wav.getInt());
            if (size < 0 || size > wav.remaining()) throw new IOException("Invalid speech WAV chunk");
            if (chunk == WavUtil.FMT_FOURCC) format = readFormat(wav, size);
            else if (chunk == WavUtil.DATA_FOURCC) return readSamples(wav, size, format);
            wav.position(wav.position() + size);
            if ((size & 1) != 0 && wav.hasRemaining()) wav.get();
        }
        throw new IOException("Missing speech WAV samples");
    }

    private static ByteBuffer readFormat(ByteBuffer wav, int size) throws IOException {
        ByteBuffer format = wav.slice().order(ByteOrder.LITTLE_ENDIAN);
        if (size < 16 || format.getShort(0) != WavUtil.TYPE_PCM || format.getShort(14) != 16) throw new IOException("Unsupported speech WAV format");
        return format;
    }

    private static Pcm readSamples(ByteBuffer wav, int size, @Nullable ByteBuffer format) throws IOException {
        if (format == null) throw new IOException("Missing speech WAV format");
        int channels = format.getShort(2);
        int sampleRate = format.getInt(4);
        if (channels <= 0 || sampleRate <= 0 || size % (channels * Short.BYTES) != 0) throw new IOException("Invalid speech WAV samples");
        wav.limit(wav.position() + size);
        return new Pcm(wav.slice(), sampleRate, channels);
    }

    record Pcm(ByteBuffer data, int sampleRate, int channels) {

        void write(File file, long startMs, long endMs) throws IOException {
            int stride = channels * Short.BYTES;
            int start = Math.toIntExact(startMs * sampleRate / 1000 * stride);
            int end = (int) Math.min(data.limit(), endMs * sampleRate / 1000 * stride);
            if (start < 0 || start >= end) throw new IOException("Missing samples for speech segment");
            ByteBuffer samples = data.duplicate();
            samples.limit(end);
            samples.position(start);
            SpeechAudioFile.write(file, samples.slice(), sampleRate, channels);
        }
    }
}
