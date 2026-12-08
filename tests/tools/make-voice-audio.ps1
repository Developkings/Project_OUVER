<#
Makes the voice-identification test audio (M04c) with the Windows speech voices, offline.
Test content, English only. See tests/fixtures/README.md, section "voices", for the whole recipe.

  powershell -NoProfile -File tests/tools/make-voice-audio.ps1 -Out tests/fixtures/audio/voices

Four synthetic speakers: Zira (SAPI desktop voice, en-US), George, Hazel and Susan (Windows OneCore
voices through WinRT, en-GB). Each says 4 enrolment sentences (e1-e4), 3 held-out sentences (h1-h3)
and one short word (s1). The instrumented tests join sentences into conversations themselves,
with two seconds of silence between them. Output is 16 kHz mono 16-bit with a low noise floor.
Writes manifest.tsv: file, voice, role, text.
#>
param([Parameter(Mandatory = $true)][string]$Out)
$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Speech
Add-Type -AssemblyName System.Runtime.WindowsRuntime
$null = [Windows.Media.SpeechSynthesis.SpeechSynthesizer, Windows.Media.SpeechSynthesis, ContentType = WindowsRuntime]
$null = [Windows.Storage.Streams.DataReader, Windows.Storage.Streams, ContentType = WindowsRuntime]

$enrol = @(
  'The weather was warm and the market was full of fresh fruit.',
  'Please remember to close the window before you leave the house.',
  'My brother drives an old blue car that makes a funny noise.',
  'We walked along the river until the sun went down behind the hills.'
)
$held = @(
  'Could you pass me the bread and a little more butter, please?',
  'The train to the city leaves at half past seven every morning.',
  'She painted the kitchen yellow because it felt brighter that way.'
)
$short = 'Yes.'
$voices = @('zira', 'george', 'hazel', 'susan', 'deep')
$oneCore = @{ george = 'Microsoft George'; hazel = 'Microsoft Hazel'; susan = 'Microsoft Susan'; deep = 'Microsoft Susan' }
$sapiVoice = @{ zira = 'Microsoft Zira Desktop' }
# Susan and Hazel sound alike to the speaker model (cosine 0.94): they are the "close voices" case.
# 'deep' is Susan played at 0.8 speed (lower pitch and formants, as a larger speaker): the model
# hears it as another person. Speed perturbation is the usual way to make new speakers for x-vectors.
$speed = @{ deep = 0.8 }

$sapi = New-Object System.Speech.Synthesis.SpeechSynthesizer
$sapi.SelectVoice('Microsoft Zira Desktop')
$sapiFormat = New-Object System.Speech.AudioFormat.SpeechAudioFormatInfo(16000, [System.Speech.AudioFormat.AudioBitsPerSample]::Sixteen, [System.Speech.AudioFormat.AudioChannel]::Mono)
$winrt = New-Object Windows.Media.SpeechSynthesis.SpeechSynthesizer
$asTask = [System.WindowsRuntimeSystemExtensions].GetMethods() | Where-Object {
  $_.Name -eq 'AsTask' -and $_.GetParameters().Count -eq 1 -and $_.GetParameters()[0].ParameterType.Name -eq 'IAsyncOperation`1'
} | Select-Object -First 1
$seed = [uint32]4242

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

function Speak([string]$voice, [string]$text) {
  if ($sapiVoice.ContainsKey($voice)) {
    $sapi.SelectVoice($sapiVoice[$voice])
    $ms = New-Object System.IO.MemoryStream
    $sapi.SetOutputToAudioStream($ms, $sapiFormat)
    $sapi.Speak($text)
    $sapi.SetOutputToNull()
    $raw = $ms.ToArray()
    $s = New-Object 'int16[]' ([int]($raw.Length / 2))
    [Buffer]::BlockCopy($raw, 0, $s, 0, $s.Length * 2)
    return , (Trim-Quiet $s)
  }
  $winrt.Voice = [Windows.Media.SpeechSynthesis.SpeechSynthesizer]::AllVoices | Where-Object { $_.DisplayName -eq $oneCore[$voice] } | Select-Object -First 1
  $stream = Wait-Op ($winrt.SynthesizeTextToStreamAsync($text)) ([Windows.Media.SpeechSynthesis.SpeechSynthesisStream])
  $reader = New-Object Windows.Storage.Streams.DataReader($stream.GetInputStreamAt(0))
  $null = Wait-Op ($reader.LoadAsync([uint32]$stream.Size)) ([uint32])
  $bytes = New-Object 'byte[]' ([int]$stream.Size)
  $reader.ReadBytes($bytes)
  $s = Read-Pcm16k $bytes
  if ($speed.ContainsKey($voice)) { $s = Set-Speed $s $speed[$voice] }
  return , (Trim-Quiet $s)
}

# Plays the samples at another speed (linear resampling): below 1 is slower and lower.
function Set-Speed([int16[]]$s, [double]$factor) {
  $n = [int][Math]::Floor($s.Length / $factor)
  $out = New-Object 'int16[]' $n
  for ($k = 0; $k -lt $n; $k++) {
    $x = $k * $factor; $a = [int][Math]::Floor($x); $t = $x - $a
    $b = [Math]::Min($a + 1, $s.Length - 1)
    $out[$k] = [int16][Math]::Round($s[$a] * (1 - $t) + $s[$b] * $t)
  }
  return , $out
}

# Cuts silence at both ends down to 0.15 s.
function Trim-Quiet([int16[]]$s) {
  $first = 0; while ($first -lt $s.Length -and [Math]::Abs([int]$s[$first]) -lt 300) { $first++ }
  $last = $s.Length - 1; while ($last -gt $first -and [Math]::Abs([int]$s[$last]) -lt 300) { $last-- }
  $from = [Math]::Max(0, $first - 2400); $to = [Math]::Min($s.Length - 1, $last + 2400)
  $out = New-Object 'int16[]' ($to - $from + 1)
  [Array]::Copy($s, $from, $out, 0, $out.Length)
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
$rows.Add("file`tvoice`trole`ttext")
foreach ($v in $voices) {
  $n = 1
  foreach ($t in $enrol) { $f = "$v-e$n.wav"; Write-Wav (Join-Path $Out $f) (Add-Noise (Speak $v $t) 40); $rows.Add("$f`t$v`tenrol`t$t"); $n++ }
  $n = 1
  foreach ($t in $held) { $f = "$v-h$n.wav"; Write-Wav (Join-Path $Out $f) (Add-Noise (Speak $v $t) 40); $rows.Add("$f`t$v`theld`t$t"); $n++ }
  $f = "$v-s1.wav"; Write-Wav (Join-Path $Out $f) (Add-Noise (Speak $v $short) 40); $rows.Add("$f`t$v`tshort`t$short")
}
[System.IO.File]::WriteAllLines((Join-Path $Out 'manifest.tsv'), $rows)
Write-Output "Wrote $($rows.Count - 1) files to $Out"
