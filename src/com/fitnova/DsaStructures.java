package com.fitnova;

import java.util.*;

/** Course-level custom DSA implementations used by FitNova services. */
public final class DsaStructures {
    private DsaStructures() {}

    public static class HashTable<K,V> {
        private static class Node<K,V>{ K key; V value; Node<K,V> next; Node(K k,V v,Node<K,V> n){key=k;value=v;next=n;} }
        private final Node<K,V>[] buckets;
        @SuppressWarnings("unchecked") public HashTable(int capacity){buckets=(Node<K,V>[])new Node[Math.max(5,capacity)];}
        public void put(K key,V value){int i=Math.floorMod(key.hashCode(),buckets.length); for(Node<K,V> n=buckets[i];n!=null;n=n.next)if(n.key.equals(key)){n.value=value;return;} buckets[i]=new Node<>(key,value,buckets[i]);}
        public V get(K key){int i=Math.floorMod(key.hashCode(),buckets.length);for(Node<K,V> n=buckets[i];n!=null;n=n.next)if(n.key.equals(key))return n.value;return null;}
    }

    public static class ProductTree {
        private static class Node { int key; String name; Node left,right; Node(int k,String n){key=k;name=n;} }
        private Node root;
        public void insert(int id,String name){root=insert(root,id,name);}
        private Node insert(Node n,int id,String name){if(n==null)return new Node(id,name);if(id<n.key)n.left=insert(n.left,id,name);else if(id>n.key)n.right=insert(n.right,id,name);return n;}
        public List<String> inOrder(){List<String> out=new ArrayList<>();walk(root,out);return out;}
        private void walk(Node n,List<String> out){if(n!=null){walk(n.left,out);out.add(n.key+": "+n.name);walk(n.right,out);}}
    }

    public static class MaxHeap<T> {
        private final List<T> heap=new ArrayList<>(); private final Comparator<T> comparator;
        public MaxHeap(Comparator<T> c){comparator=c;}
        public void add(T value){heap.add(value);int i=heap.size()-1;while(i>0){int p=(i-1)/2;if(comparator.compare(heap.get(i),heap.get(p))<=0)break;Collections.swap(heap,i,p);i=p;}}
        public T removeMax(){if(heap.isEmpty())return null;T max=heap.get(0),last=heap.remove(heap.size()-1);if(!heap.isEmpty()){heap.set(0,last);int i=0;while(true){int l=2*i+1,r=l+1,b=i;if(l<heap.size()&&comparator.compare(heap.get(l),heap.get(b))>0)b=l;if(r<heap.size()&&comparator.compare(heap.get(r),heap.get(b))>0)b=r;if(b==i)break;Collections.swap(heap,i,b);i=b;}}return max;}
        public boolean isEmpty(){return heap.isEmpty();}
    }

    public static class SimpleStack<T>{private final List<T> a=new ArrayList<>();public void push(T v){a.add(v);}public T pop(){return a.isEmpty()?null:a.remove(a.size()-1);}public T peek(){return a.isEmpty()?null:a.get(a.size()-1);} }
    public static class SimpleQueue<T>{private final LinkedList<T> q=new LinkedList<>();public void enqueue(T v){q.addLast(v);}public T dequeue(){return q.isEmpty()?null:q.removeFirst();}public boolean isEmpty(){return q.isEmpty();}}

    public static class OutfitGraph {
        private final Map<String,List<String>> edges=new HashMap<>();
        public void connect(String a,String b){edges.computeIfAbsent(a,k->new ArrayList<>()).add(b);edges.computeIfAbsent(b,k->new ArrayList<>()).add(a);}
        public List<String> suggestions(String item){return edges.getOrDefault(item,List.of());}
    }

    public static <T> void mergeSort(List<T> values,Comparator<T> cmp){if(values.size()<2)return;List<T> temp=new ArrayList<>(values);sort(values,temp,0,values.size()-1,cmp);}
    private static <T> void sort(List<T>a,List<T>t,int lo,int hi,Comparator<T>c){if(lo>=hi)return;int mid=(lo+hi)/2;sort(a,t,lo,mid,c);sort(a,t,mid+1,hi,c);int i=lo,j=mid+1,k=lo;while(i<=mid&&j<=hi)t.set(k++,c.compare(a.get(i),a.get(j))<=0?a.get(i++):a.get(j++));while(i<=mid)t.set(k++,a.get(i++));while(j<=hi)t.set(k++,a.get(j++));for(int x=lo;x<=hi;x++)a.set(x,t.get(x));}
    public static int binarySearch(List<Integer> sorted,int target){int lo=0,hi=sorted.size()-1;while(lo<=hi){int mid=lo+(hi-lo)/2;if(sorted.get(mid)==target)return mid;if(sorted.get(mid)<target)lo=mid+1;else hi=mid-1;}return -1;}
}
