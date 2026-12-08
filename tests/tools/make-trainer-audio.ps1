<#
Makes the speech trainer's recorded test audio (M09a) with the Windows speech voices, offline.
Test content, English only. See tests/fixtures/README.md, section "trainer", for the whole recipe.

  powershell -NoProfile -File tests/tools/make-trainer-audio.ps1 -Out tests/fixtures/audio/trainer

Four synthetic speakers: Zira (SAPI desktop voice, en-US), George, Hazel and Susan (Windows OneCore
voices through WinRT, en-GB). No Portuguese voice is installed on this PC, so every take is English.
Per speaker:
  stop     pah bah tah dah kah gah, at two speeds       (voiced against voiceless stops)
  hiss     sea she sue shoe sip ship                    (s against sh)
  held     heed head hard hoard who'd, at two speeds    (vowels: medium calibrates, fast is held out)
The five vowels said alone through IPA phonemes were tried and dropped: the OneCore voices say
other vowels than the ones asked for (for /e/ they say a vowel near /ae/).
Output is 16 kHz mono 16-bit with a low noise floor. Writes manifest.tsv: file, voice, role, target, text.
#>
param([Parameter(Mandatory = $true)][string]$Out)
$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Speech
Add-Type -AssemblyName System.Runtime.WindowsRuntime
$null = [Windows.Media.SpeechSynthesis.SpeechSynthesizer, Windows.Media.SpeechSynthesis, ContentType = WindowsRuntime]
$null = [Windows.Storage.Streams.DataReader, Windows.Storage.Streams, ContentType = WindowsRuntime]

# target, text: the target is the consonant (stops, hiss) or the vowel (cal, held).
$stops = @(@('p', 'pah'), @('b', 'bah'), @('t', 'tah'), @('d', 'dah'), @('k', 'kah'), @('g', 'gah'))
$hiss = @(@('s', 'sea'), @('sh', 'she'), @('s', 'sue'), @('sh', 'shoe'), @('s', 'sip'), @('sh', 'ship'))
$held = @(@('i', 'heed'), @('e', 'head'), @('a', 'hard'), @('o', 'hoard'), @('u', "who'd"))
$voices = @('zira', 'george', 'hazel', 'susan')
$oneCore = @{ george = 'Microsoft George'; hazel = 'Microsoft Hazel'; susan = 'Microsoft Susan' }

$sapi = New-Object System.Speech.Synthesis.SpeechSynthesizer
$sapi.SelectVoice('Microsoft Zira Desktop')
$sapiFormat = New-Object System.Speech.AudioFormat.SpeechAudioFormatInfo(16000, [System.Speech.AudioFormat.AudioBitsPerSample]::Sixteen, [System.Speech.AudioFormat.AudioChannel]::Mono)
$winrt = New-Object Windows.Media.SpeechSynthesis.SpeechSynthesizer
$asTask = [System.WindowsRuntimeSystemExtensions].GetMethods() | Where-Object {
  $_.Name -eq 'AsTask' -and $_.GetParameters().Count -eq 1 -and $_.GetParameters()[0].ParameterType.Name -eq 'IAsyncOperation`1'
} | Select-Object -First 1
$seed = [uint32]9090

function Wait-Op($op, [type]$type) {
  $task = $asTask.MakeGenericMethod($type).Invoke($null, @($op))
  $task.Wait() | Out-Null
  return $task.Result
}

# Returns 16 kHz mono int16 samples of any 16-bit PCM WAV, resampled linearly when needed.
function Read-Pcm16k([byte[]]$wav) {
  $i = 12; $rate = 0; $channels = 0; $data = -1; $size = 0
  while ($i -lt $wav.Length - 8) {
    $id = [System.Text.Encoding]::ASCII.GetString($wav, $i, 4)
    $len = [BitConverter]::ToInt32($wav, $i + 4)
    if ($id -eq 'fmt ') { $channels = [BitConverter]::ToInt16($wav, $i + 10); $rate = [BitConverter]::ToInt32($wav, $i + 12) }
    if ($id -eq 'data') { $data = $i + 8; $size = [Math]::Min($len, $wav.Length - $data); break }
    $i += 8 + $len + ($len % 2)
  }
  if ($data -lt 0) { throw 'no data chunk' }
  $frames = [int]($size / (2 * $channels))
  $mono = New-Object 'double[]' $frames
  for ($f = 0; $f -lt $frames; $f++) {
    $sum = 0.0
    for ($c = 0; $c -lt $channels; $c++) { $sum += [BitConverter]::ToInt16($wav, $data + 2 * ($f * $channels + $c)) }
    $mono[$f] = $sum / $channels
  }
  $n = [int][Math]::Floor($frames * 16000.0 / $rate)
  $out = New-Object 'int16[]' $n
  for ($k = 0; $k -lt $n; $k++) {
    $x = $k * $rate / 16000.0; $a = [int][Math]::Floor($x); $t = $x - $a
    $b = [Math]::Min($a + 1, $frames - 1)
    $out[$k] = [int16][Math]::Max(-32768, [Math]::Min(32767, [Math]::Round($mono[$a] * (1 - $t) + $mono[$b] * $t)))
  }
  return , $out
}

# Says plain text. $rate: SSML prosody rate such as 'slow'.
function Speak([string]$voice, [string]$text, [string]$rate) {
  $lang = if ($voice -eq 'zira') { 'en-US' } else { 'en-GB' }
  $inner = [System.Security.SecurityElement]::Escape($text)
  $ssml = "<speak version='1.0' xmlns='http://www.w3.org/2001/10/synthesis' xml:lang='$lang'><prosody rate='$rate'>$inner</prosody></speak>"
  if ($voice -eq 'zira') {
    $ms = New-Object System.IO.MemoryStream
    $sapi.SetOutputToAudioStream($ms, $sapiFormat)
    $sapi.SpeakSsml($ssml)
    $sapi.SetOutputToNull()
    $raw = $ms.ToArray()
    $s = New-Object 'int16[]' ([int]($raw.Length / 2))
    [Buffer]::BlockCopy($raw, 0, $s, 0, $s.Length * 2)
    return , (Trim-Quiet $s)
  }
  $winrt.Voice = [Windows.Media.SpeechSynthesis.SpeechSynthesizer]::AllVoices | Where-Object { $_.DisplayName -eq $oneCore[$voice] } | Select-Object -First 1
  $stream = Wait-Op ($winrt.SynthesizeSsmlToStreamAsync($ssml)) ([Windows.Media.SpeechSynthesis.SpeechSynthesisStream])
  $reader = New-Object Windows.Storage.Streams.DataReader($stream.GetInputStreamAt(0))
  $null = Wait-Op ($reader.LoadAsync([uint32]$stream.Size)) ([uint32])
  $bytes = New-Object 'byte[]' ([int]$stream.Size)
  $reader.ReadBytes($bytes)
  return , (Trim-Quiet (Read-Pcm16k $bytes))
}

# Cuts silence at both ends down to 0.2 s, so every take starts with some room noise.
function Trim-Quiet([int16[]]$s) {
  $first = 0; while ($first -lt $s.Length -and [Math]::Abs([int]$s[$first]) -lt 300) { $first++ }
  $last = $s.Length - 1; while ($last -gt $first -and [Math]::Abs([int]$s[$last]) -lt 300) { $last-- }
  $from = [Math]::Max(0, $first - 3200); $to = [Math]::Min($s.Length - 1, $last + 3200)
  $out = New-Object 'int16[]' ($to - $from + 1)
  [Array]::Copy($s, $from, $out, 0, $out.Length)
  # Pad to a full 0.2 s of lead-in when the voice started sooner.
  $pad = 3200 - ($first - $from)
  if ($pad -gt 0) { $p = New-Object 'int16[]' ($out.Length + $pad); [Array]::Copy($out, 0, $p, $pad, $out.Length); $out = $p }
  return , $out
}

# Adds a low noise floor (a quiet room), deterministic from the seed.
function Add-Noise([int16[]]$s, [int]$level) {
  $out = New-Object 'int16[]' $s.Length
  for ($i = 0; $i -lt $s.Length; $i++) {
    $script:seed = [uint32](([uint64]$script:seed * 1103515245 + 12345) % 4294967296)
    $n = [int](($script:seed / 4294967296.0) * 2 * $level) - $level
    $out[$i] = [int16][Math]::Max(-32768, [Math]::Min(32767, [int]$s[$i] + $n))
  }
  return , $out
}

function Write-Wav([string]$path, [int16[]]$s) {
  $ms = New-Object System.IO.MemoryStream
  $w = New-Object System.IO.BinaryWriter($ms)
  $bytes = $s.Length * 2
  $w.Write([System.Text.Encoding]::ASCII.GetBytes('RIFF')); $w.Write([int](36 + $bytes))
  $w.Write([System.Text.Encoding]::ASCII.GetBytes('WAVEfmt ')); $w.Write([int]16); $w.Write([int16]1); $w.Write([int16]1)
  $w.Write([int]16000); $w.Write([int]32000); $w.Write([int16]2); $w.Write([int16]16)
  $w.Write([System.Text.Encoding]::ASCII.GetBytes('data')); $w.Write([int]$bytes)
  $buf = New-Object 'byte[]' $bytes
  [Buffer]::BlockCopy($s, 0, $buf, 0, $bytes)
  $w.Write($buf); $w.Flush()
  [System.IO.File]::WriteAllBytes($path, $ms.ToArray())
}

New-Item -ItemType Directory -Force -Path $Out | Out-Null
$rows = New-Object System.Collections.Generic.List[string]
$rows.Add("file`tvoice`trole`ttarget`ttext")
function Add-Take([string]$voice, [string]$role, [string]$target, [string]$text, [string]$rate, [string]$tag) {
  $f = "$voice-$role-$tag.wav"
  Write-Wav (Join-Path $Out $f) (Add-Noise (Speak $voice $text $rate) 40)
  $rows.Add("$f`t$voice`t$role`t$target`t$text")
}
foreach ($v in $voices) {
  foreach ($r in @('medium', 'slow')) { foreach ($s in $stops) { Add-Take $v 'stop' $s[0] $s[1] $r "$($s[1])-$r" } }
  foreach ($s in $hiss) { Add-Take $v 'hiss' $s[0] $s[1] 'medium' $s[1] }
  foreach ($r in @('medium', 'fast')) { foreach ($s in $held) { Add-Take $v 'held' $s[0] $s[1] $r "$($s[0])-$r" } }
}
[System.IO.File]::WriteAllLines((Join-Path $Out 'manifest.tsv'), $rows)
Write-Output "Wrote $($rows.Count - 1) files to $Out"
