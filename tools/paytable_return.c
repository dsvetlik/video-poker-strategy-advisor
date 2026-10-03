// Exact optimal-play return for a Jacks or Better pay table.
//
// Source of the figures in PayoutTable.OPTIMAL_RETURNS. For each of the 2,598,960 deals it
// takes the best of the 32 holds by expected value and averages the result.
//
//   cc -O2 -o paytable_return tools/paytable_return.c
//   ./paytable_return 9 6        # full house and flush payouts -> 9/6: 99.543904%
//
// For every k-subset of the deck, T[k] holds the total pay of all 5-card hands containing it;
// the value of holding H while discarding D is then inclusion-exclusion over subsets of D.
// Runs in a few seconds. Only the full house and flush payouts vary; the rest are the
// standard 800/50/25/4/3/2/1, so other games need the pay[] table and score() extended.
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
static long long C[53][6];
static long long *T[6];
static int pay[9];
static long long idx(const int *c, int k){ long long r=0; for(int i=0;i<k;i++) r+=C[c[i]][i+1]; return r; }
static int score(const int *h){
  int rc[13]={0}, flush=1;
  for(int i=0;i<5;i++){ rc[h[i]/4]++; if(h[i]%4!=h[0]%4) flush=0; }
  int pairs=0,trips=0,quads=0,hp=0,lo=13,hi=-1,distinct=0;
  for(int r=0;r<13;r++){ if(!rc[r])continue; distinct++; if(r<lo)lo=r; if(r>hi)hi=r;
    if(rc[r]==2){pairs++; if(r>=9)hp=1;} if(rc[r]==3)trips++; if(rc[r]==4)quads++; }
  int straight=0;
  if(distinct==5){ if(hi-lo==4)straight=1; if(rc[12]&&rc[0]&&rc[1]&&rc[2]&&rc[3])straight=1; }
  if(straight&&flush) return (lo==8)?pay[0]:pay[1];
  if(quads) return pay[2];
  if(trips&&pairs) return pay[3];
  if(flush) return pay[4];
  if(straight) return pay[5];
  if(trips) return pay[6];
  if(pairs==2) return pay[7];
  if(pairs==1&&hp) return pay[8];
  return 0;
}
int main(int argc,char**argv){
  if(argc!=3){ fprintf(stderr,"usage: %s <full house> <flush>\n",argv[0]); return 1; }
  for(int n=0;n<=52;n++){ C[n][0]=1; for(int k=1;k<=5;k++) C[n][k]= n? C[n-1][k-1]+C[n-1][k] : 0; }
  int base[9]={800,50,25,9,6,4,3,2,1}; memcpy(pay,base,sizeof pay);
  pay[3]=atoi(argv[1]); pay[4]=atoi(argv[2]);
  for(int k=0;k<=5;k++) T[k]=calloc(C[52][k],sizeof(long long));
  int h[5], s[5];
  for(h[0]=0;h[0]<52;h[0]++)for(h[1]=h[0]+1;h[1]<52;h[1]++)for(h[2]=h[1]+1;h[2]<52;h[2]++)
  for(h[3]=h[2]+1;h[3]<52;h[3]++)for(h[4]=h[3]+1;h[4]<52;h[4]++){
    int p=score(h); if(!p)continue;
    for(int m=0;m<32;m++){ int k=0; for(int i=0;i<5;i++) if(m>>i&1) s[k++]=h[i]; T[k][idx(s,k)]+=p; }
  }
  double total=0;
  for(h[0]=0;h[0]<52;h[0]++)for(h[1]=h[0]+1;h[1]<52;h[1]++)for(h[2]=h[1]+1;h[2]<52;h[2]++)
  for(h[3]=h[2]+1;h[3]<52;h[3]++)for(h[4]=h[3]+1;h[4]<52;h[4]++){
    long long sub[32];
    for(int m=0;m<32;m++){ int k=0; for(int i=0;i<5;i++) if(m>>i&1) s[k++]=h[i]; sub[m]=T[k][idx(s,k)]; }
    double best=-1;
    for(int H=0;H<32;H++){ int D=31^H; long long v=0;
      for(int S=D;;S=(S-1)&D){ v += (__builtin_popcount(S)&1)? -sub[H|S] : sub[H|S]; if(!S)break; }
      double ev=(double)v/C[47][5-__builtin_popcount(H)];
      if(ev>best)best=ev; }
    total+=best;
  }
  printf("%s/%s: %.6f%%\n",argv[1],argv[2],100*total/C[52][5]);
}
