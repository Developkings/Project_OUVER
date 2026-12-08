<#
Makes the raw takes of tests/fixtures/sample-session.zip with the Windows speech voices, offline.
Test content, English only. See tests/fixtures/README.md for the whole fixture recipe.

  powershell -File tests/tools/make-sample-takes.ps1 -Out app/build/fixture-raw

Three "speakers", four prompts, five takes each:
  01  Microsoft Zira (en-US), plain pronunciation
  02  Microsoft Hazel (en-GB), plain pronunciation
  03  Microsoft Zira, deliberately altered pronunciation (respelled words)
Takes differ in speed, pitch, loudness and background noise, so no two takes are the same.
Silence at both ends is cut down to 0.1 s, to keep the fixture small.
Output: takes/sNN/session1/II-T.wav (16 kHz mono 16-bit) and takes.tsv (speaker, index, prompt, kind, take).
#>
param([Parameter(Mandatory = $true)][string]$Out)
$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Speech

$prompts = @(
  @{ Index = 1; Text = 'fish';  Kind = 'word';     Altered = 'fiss' },
  @{ Index = 2; Text = 'seven'; Kind = 'word';     Altered = 'sebben' },
  @{ Index = 3; Text = 'water'; Kind = 'word';     Altered = 'wodda' },
  @{ Index = 4; Text = 'ba';    Kind = 'syllable'; Altered = 'mba' }
)
$speakers = @(
  @{ Id = 1; Voice = 'Microsoft Zira Desktop';  Altered = $false },
  @{ Id = 2; Voice = 'Microsoft Hazel Desktop'; Altered = $false },
  @{ Id = 3; Voice = 'Microsoft Zira Desktop';  Altered = $true }
)
# Per take: speaking rate (SAPI -10..10), pitch, loudness factor and noise level (peak sample units).
$takes = @(
  @{ Rate = 0;  Pitch = 'medium'; Gain = 1.0;  Noise = 60 },
  @{ Rate = 2;  Pitch = 'high';   Gain = 0.7;  Noise = 120 },
  @{ Rate = -2; Pitch = 'low';    Gain = 0.85; Noise = 40 },
  @{ Rate = 1;  Pitch = 'medium'; Gain = 0.5;  Noise = 200 },
  @{ Rate = -1; Pitch = 'high';   Gain = 0.95; Noise = 90 }
)

$format = New-Object System.Speech.AudioFormat.SpeechAudioFormatInfo(16000, [System.Speech.AudioFormat.AudioBitsPerSample]::Sixteen, [System.Speech.AudioFormat.AudioChannel]::Mono)
$synth = New-Object System.Speech.Synthesis.SpeechSynthesizer
$rows = New-Object System.Collections.Generic.List[string]
$seed = [uint32]12345

function Read-Pcm([byte[]]$wav) {
  # SAPI writes a plain 44-byte header; find the data chunk to be safe.
  $i = 12
  while ($i -lt $wav.Length - 8) {
    $id = [System.Text.Encoding]::ASCII.GetString($wav, $i, 4)
    $size = [BitConverter]::ToInt32($wav, $i + 4)
    if ($id -eq 'data') { break }
    $i += 8 + $size
  }
  $n = [int]($size / 2)
  $s = New-Object 'int16[]' $n
  [Buffer]::BlockCopy($wav, $i + 8, $s, 0, $n * 2)
  return ,$s
}

function Write-Wav([string]$path, [int16[]]$s) {
  $ms = New-Object System.IO.MemoryStream
  $w = New-Object System.IO.BinaryWriter($ms)
  $w.Write([Text.Encoding]::ASCII.GetBytes('RIFF')); $w.Write([int](36 + $s.Length * 2))
  $w.Write([Text.Encoding]::ASCII.GetBytes('WAVEfmt ')); $w.Write([int]16)
  $w.Write([int16]1); $w.Write([int16]1); $w.Write([int]16000); $w.Write([int]32000)
  $w.Write([int16]2); $w.Write([int16]16)
  $w.Write([Text.Encoding]::ASCII.GetBytes('data')); $w.Write([int]($s.Length * 2))
  $bytes = New-Object byte[] ($s.Length * 2)
  [Buffer]::BlockCopy($s, 0, $bytes, 0, $bytes.Length)
  $w.Write($bytes); $w.Flush()
  [IO.File]::WriteAllBytes($path, $ms.ToArray())
}

foreach ($sp in $speakers) {
  $synth.SelectVoice($sp.Voice)
  $culture = $synth.Voice.Culture.Name
  foreach ($p in $prompts) {
    $say = if ($sp.Altered) { $p.Altered } else { $p.Text }
    for ($t = 0; $t -lt $takes.Count; $t++) {
      $tk = $takes[$t]
      $tmp = [IO.Path]::GetTempFileName()
      $synth.SetOutputToWaveFile($tmp, $format)
      $synth.Rate = $tk.Rate
      $ssml = "<speak version='1.0' xmlns='http://www.w3.org/2001/10/synthesis' xml:lang='$culture'><prosody pitch='$($tk.Pitch)'>$say</prosody></speak>"
      $synth.SpeakSsml($ssml)
      $synth.SetOutputToNull()
      $pcm = Read-Pcm ([IO.File]::ReadAllBytes($tmp))
      Remove-Item $tmp

      # Cut silence: keep from 0.1 s before the first loud sample to 0.1 s after the last.
      $first = 0; while ($first -lt $pcm.Length -and [Math]::Abs([int]$pcm[$first]) -lt 300) { $first++ }
      $last = $pcm.Length - 1; while ($last -gt $first -and [Math]::Abs([int]$pcm[$last]) -lt 300) { $last-- }
      $from = [Math]::Max(0, $first - 1600); $to = [Math]::Min($pcm.Length - 1, $last + 1600)
      $clip = New-Object 'int16[]' ($to - $from + 1)
      for ($k = 0; $k -lt $clip.Length; $k++) {
        # Fixed-seed noise (a linear congruential generator), so the fixture can be made again bit for bit.
        $seed = [uint32](([uint64]$seed * 1664525 + 1013904223) % 4294967296)
        $noise = (($seed / 4294967295.0) * 2 - 1) * $tk.Noise
        $v = [Math]::Round($pcm[$from + $k] * $tk.Gain + $noise)
        $clip[$k] = [int16][Math]::Max(-32768, [Math]::Min(32767, $v))
      }
      $dir = Join-Path $Out ('takes/s{0:D2}/session1' -f $sp.Id)
      New-Item -ItemType Directory -Force $dir | Out-Null
      Write-Wav (Join-Path $dir ('{0:D2}-{1}.wav' -f $p.Index, ($t + 1))) $clip
      $rows.Add(("{0}`t{1}`t{2}`t{3}`t{4}" -f $sp.Id, $p.Index, $p.Text, $p.Kind, ($t + 1)))
    }
  }
}
$synth.Dispose()
[IO.File]::WriteAllText((Join-Path $Out 'takes.tsv'), ($rows -join "`n") + "`n")
Write-Output "Wrote $($rows.Count) takes to $Out"
