<#
Makes tests/fixtures/dictionary.zip, the sound dictionary's fixture (M08 Done when 1), with the
Windows speech voices, offline. Test content, English only. Recipe: tests/fixtures/README.md.

  powershell -NoProfile -File tests/tools/make-dictionary-takes.ps1 -Out tests/fixtures/dictionary.zip

Two synthetic users, so the matching limits are chosen on one and measured on the other:
  test  Microsoft Zira (en-US): 50 words and phrases, 16 of them respelled for an altered
        pronunciation; 5 takes each (takes 1-3 teach, 4-5 held out, said faster or slower than any
        teach take); then 50 out-of-vocabulary takes, 10 of them near neighbours of taught words.
  tune  Microsoft Hazel (en-GB): 15 words (5 altered), 5 takes each, and 15 out-of-vocabulary takes.
Takes differ in speed, pitch, loudness and background noise. Silence at both ends is cut to 0.1 s.
Inside the zip: manifest.tsv (user, word, role, take, file; role is teach, held or oov) and the WAVs
(16 kHz mono 16-bit).
#>
param([Parameter(Mandatory = $true)][string]$Out)
$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Speech
Add-Type -AssemblyName System.IO.Compression.FileSystem

# Word, then what the voice is made to say (a respelling gives the altered pronunciation).
$testWords = @(
  @('water', 'wodda'), @('coffee, please', 'coffee, please'), @('bathroom', 'baffroom'), @('hello', 'hello'),
  @('thank you', 'tank you'), @('yes please', 'yes please'), @('no thanks', 'no thanks'), @('help', 'help'),
  @('doctor', 'dokka'), @('medicine', 'medicine'), @('tired', 'tired'), @('hungry', 'hungwy'),
  @('cold', 'cold'), @('hot', 'hot'), @('mum', 'mum'), @('dad', 'dad'), @('bread', 'bwed'), @('apple', 'apple'),
  @('sleep', 'sleep'), @('outside', 'outside'), @('television', 'television'), @('telephone', 'tellyfone'),
  @('music', 'music'), @('again', 'again'), @('stop', 'stop'), @('more', 'more'), @('finished', 'finished'),
  @('good morning', 'good morning'), @('good night', 'good night'), @('pain', 'pay'), @('kitchen', 'kitchin'),
  @('shoes', 'shoes'), @('coat', 'coat'), @('car', 'car'), @('bus', 'bus'), @('school', 'skool'),
  @('friend', 'fwend'), @('sorry', 'sorry'), @('wait', 'wait'), @('chocolate', 'choclit'), @('orange', 'orange'),
  @('banana', 'nana'), @('garden', 'garden'), @('window', 'window'), @('tomorrow', 'tomowow'),
  @('yesterday', 'yesterday'), @('seven', 'sebben'), @('fish', 'fiss'), @('umbrella', 'umbwella'),
  @('birthday', 'birthday')
)
# The first ten are near neighbours of taught words (waiter/water, dish/fish, ...).
$testOov = @(
  'waiter', 'coffin', 'dish', 'heaven', 'bed', 'shop', 'pen', 'boat', 'kitten', 'door',
  'table', 'pencil', 'river', 'mountain', 'yellow', 'purple', 'computer', 'elephant', 'guitar', 'rabbit',
  'sandwich', 'blanket', 'ticket', 'holiday', 'monkey', 'pizza', 'butter', 'flower', 'candle', 'hammer',
  'ladder', 'mirror', 'pillow', 'rocket', 'salad', 'tiger', 'violin', 'wallet', 'zebra', 'lemon',
  'jacket', 'cheese please', 'see you later', 'how are you', 'what time is it', 'turn it off',
  'my name is', 'open the door', 'I do not know', 'newspaper'
)
$tuneWords = @(
  @('lunch', 'lunch'), @('dinner', 'dinna'), @('juice', 'juice'), @('milk', 'mik'), @('towel', 'towel'),
  @('blue', 'bloo'), @('red', 'red'), @('green', 'gween'), @('cat', 'cat'), @('dog', 'dog'), @('book', 'book'),
  @('phone charger', 'phone charger'), @('glasses', 'gwasses'), @('keys', 'keys'), @('radio', 'radio')
)
$tuneOov = @('plate', 'cup', 'spoon', 'fork', 'chair', 'lamp', 'box', 'sock', 'hat', 'brush', 'lump', 'drink', 'mill', 'dug', 'cut')

# Teach takes 1-3 and held-out takes 4-5 use different speeds, so a held take is never a copy of a teach take.
$takes = @(
  @{ Rate = 0;  Pitch = 'medium'; Gain = 1.0;  Noise = 60 },
  @{ Rate = 1;  Pitch = 'high';   Gain = 0.7;  Noise = 120 },
  @{ Rate = -1; Pitch = 'low';    Gain = 0.85; Noise = 40 },
  @{ Rate = 2;  Pitch = 'medium'; Gain = 0.55; Noise = 180 },
  @{ Rate = -2; Pitch = 'high';   Gain = 0.95; Noise = 90 }
)

$format = New-Object System.Speech.AudioFormat.SpeechAudioFormatInfo(16000, [System.Speech.AudioFormat.AudioBitsPerSample]::Sixteen, [System.Speech.AudioFormat.AudioChannel]::Mono)
$synth = New-Object System.Speech.Synthesis.SpeechSynthesizer
$rows = New-Object System.Collections.Generic.List[string]
$rows.Add("user`tword`trole`ttake`tfile")
$script:seed = [uint32]4242
$stage = Join-Path ([IO.Path]::GetTempPath()) ('ouver-dictionary-' + [Guid]::NewGuid())
New-Item -ItemType Directory -Force $stage | Out-Null

function Read-Pcm([byte[]]$wav) {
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

function Say([string]$say, $tk, [string]$file) {
  $culture = $synth.Voice.Culture.Name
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
    $script:seed = [uint32](([uint64]$script:seed * 1664525 + 1013904223) % 4294967296)
    $noise = (($script:seed / 4294967295.0) * 2 - 1) * $tk.Noise
    $v = [Math]::Round($pcm[$from + $k] * $tk.Gain + $noise)
    $clip[$k] = [int16][Math]::Max(-32768, [Math]::Min(32767, $v))
  }
  Write-Wav (Join-Path $stage $file) $clip
}

function Make-User([string]$user, [string]$voice, $words, $oov) {
  $synth.SelectVoice($voice)
  for ($i = 0; $i -lt $words.Count; $i++) {
    for ($t = 0; $t -lt 5; $t++) {
      $role = if ($t -lt 3) { 'teach' } else { 'held' }
      $file = '{0}-w{1:D2}-{2}.wav' -f $user, ($i + 1), ($t + 1)
      Say $words[$i][1] $takes[$t] $file
      $rows.Add(("{0}`t{1}`t{2}`t{3}`t{4}" -f $user, $words[$i][0], $role, ($t + 1), $file))
    }
  }
  for ($i = 0; $i -lt $oov.Count; $i++) {
    $file = '{0}-o{1:D2}.wav' -f $user, ($i + 1)
    Say $oov[$i] $takes[$i % 5] $file
    $rows.Add(("{0}`t{1}`toov`t1`t{2}" -f $user, $oov[$i], $file))
  }
}

try {
  Make-User 'test' 'Microsoft Zira Desktop' $testWords $testOov
  Make-User 'tune' 'Microsoft Hazel Desktop' $tuneWords $tuneOov
  [IO.File]::WriteAllText((Join-Path $stage 'manifest.tsv'), ($rows -join "`n") + "`n")
  $target = [IO.Path]::GetFullPath($Out)
  if (Test-Path $target) { Remove-Item $target }
  [IO.Compression.ZipFile]::CreateFromDirectory($stage, $target, [IO.Compression.CompressionLevel]::Optimal, $false)
  Write-Output "Wrote $($rows.Count - 1) takes to $target ($([Math]::Round((Get-Item $target).Length / 1MB, 1)) MB)"
} finally {
  $synth.Dispose()
  Remove-Item -Recurse -Force $stage
}
