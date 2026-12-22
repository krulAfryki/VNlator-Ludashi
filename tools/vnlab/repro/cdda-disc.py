#!/usr/bin/env python3
# Makes ./disc, a folder that wine-patches/mcicda/0001 takes as an audio CD: one data track and
# three 3 s tone tracks (330, 440, 550 Hz). In a lab prefix:
#   ln -s $PWD/disc $WINEPREFIX/dosdevices/e:
#   wine reg add 'HKLM\Software\Wine\Drives' /v e: /d cdrom /f ; wineserver -k
import math, os, struct

SEC = 2352


def tone(hz, secs):
    return b''.join(struct.pack('<hh', *(int(9000 * math.sin(2 * math.pi * hz * i / 44100)),) * 2)
                    for i in range(int(44100 * secs)))


os.makedirs('disc/.vncdda', exist_ok=True)
toc = ['1 data 0 -']
lba = 100
for n, hz in enumerate((330, 440, 550), 2):
    data = tone(hz, 3)
    with open('disc/.vncdda/track%02d.bin' % n, 'wb') as f:
        f.write(data)
    toc.append('%d audio %d track%02d.bin' % (n, lba, n))
    lba += len(data) // SEC
toc.append('leadout %d' % lba)
with open('disc/.vncdda/toc.txt', 'w') as f:
    f.write('\n'.join(toc) + '\n')
with open('disc/readme.txt', 'w') as f:
    f.write('data\n')
print('\n'.join(toc))
